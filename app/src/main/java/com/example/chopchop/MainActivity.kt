package com.example.chopchop

import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {

    companion object {
        const val MAX_SIDE = 1536
        const val MAX_SPRITES = 24
        const val SPRITE_CAP = 512
        const val MAX_BATCH = 24
    }

    private lateinit var preview: CutoutView
    private lateinit var status: TextView
    private lateinit var hint: TextView
    private lateinit var chopButton: Button
    private lateinit var toolsPanel: View
    private lateinit var sheetRow: View
    private lateinit var eraseButton: Button
    private lateinit var restoreButton: Button
    private lateinit var undoButton: Button
    private lateinit var cropButton: Button
    private lateinit var sizeButton: Button
    private lateinit var saveButton: Button
    private lateinit var shareButton: Button
    private lateinit var colorButton: Button
    private lateinit var shadowButton: Button
    private lateinit var seeButton: Button
    private lateinit var addButton: Button
    private lateinit var sheetButton: Button
    private lateinit var batchButton: Button
    private lateinit var batchProgress: ProgressBar
    private lateinit var softSeek: SeekBar
    private lateinit var brushSeek: SeekBar
    private lateinit var lineSeek: SeekBar
    private lateinit var softLabel: TextView
    private lateinit var brushLabel: TextView
    private lateinit var lineLabel: TextView

    private var originalBitmap: Bitmap? = null
    private var chopping = false
    private var exporting = false
    private var batching = false

    @Volatile
    private var cancelBatch = false

    private val sizes = intArrayOf(64, 128, 256, 512, 0)
    private var sizeIndex = 2

    private val colorNames = arrayOf("CYAN", "GREEN", "PINK", "YELLOW", "WHITE", "BLACK")
    private val colorValues = intArrayOf(
        Color.parseColor("#00E5FF"),
        Color.parseColor("#39FF88"),
        Color.parseColor("#FF2E88"),
        Color.parseColor("#FFE600"),
        Color.parseColor("#FFFFFF"),
        Color.parseColor("#000000")
    )
    private var colorIndex = 0
    private val shadowNames = arrayOf("OFF", "HARD", "SOFT")
    private var shadowMode = 0

    private val sprites = ArrayList<Bitmap>()
    private val cellSizes = intArrayOf(64, 128, 256, 512)
    private var cellIndex = 1
    private var sheetCols = 4

    private val segmenter by lazy {
        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundBitmap()
            .build()
        SubjectSegmentation.getClient(options)
    }

    private val pickImage = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            loadImage(uri)
        } else {
            status.text = "Nothing picked. Shy scissors."
        }
    }

    private val pickMany = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_BATCH)
    ) { uris ->
        startBatch(uris)
    }

    private val takePicture = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { ok ->
        if (ok) {
            loadImage(cameraUri())
        } else {
            status.text = "No photo taken."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        preview = findViewById(R.id.preview)
        status = findViewById(R.id.status)
        hint = findViewById(R.id.hint)
        chopButton = findViewById(R.id.chopButton)
        toolsPanel = findViewById(R.id.toolsPanel)
        sheetRow = findViewById(R.id.sheetRow)
        eraseButton = findViewById(R.id.eraseButton)
        restoreButton = findViewById(R.id.restoreButton)
        undoButton = findViewById(R.id.undoButton)
        cropButton = findViewById(R.id.cropButton)
        sizeButton = findViewById(R.id.sizeButton)
        saveButton = findViewById(R.id.saveButton)
        shareButton = findViewById(R.id.shareButton)
        colorButton = findViewById(R.id.colorButton)
        shadowButton = findViewById(R.id.shadowButton)
        seeButton = findViewById(R.id.seeButton)
        addButton = findViewById(R.id.addButton)
        sheetButton = findViewById(R.id.sheetButton)
        batchButton = findViewById(R.id.batchButton)
        batchProgress = findViewById(R.id.batchProgress)
        softSeek = findViewById(R.id.softSeek)
        brushSeek = findViewById(R.id.brushSeek)
        lineSeek = findViewById(R.id.lineSeek)
        softLabel = findViewById(R.id.softLabel)
        brushLabel = findViewById(R.id.brushLabel)
        lineLabel = findViewById(R.id.lineLabel)
        val snapButton = findViewById<Button>(R.id.snapButton)
        val galleryButton = findViewById<Button>(R.id.galleryButton)
        findViewById<Button>(R.id.helpButton).setOnClickListener { Help.show(this) }
        handleShare(intent)

        chopButton.alpha = 0.4f
        undoButton.alpha = 0.4f

        preview.onUndoChanged = { can ->
            undoButton.alpha = if (can) 1f else 0.4f
        }

        snapButton.setOnClickListener {
            try {
                takePicture.launch(cameraUri())
            } catch (e: Exception) {
                status.text = "Camera won't open. Try Gallery."
            }
        }

        galleryButton.setOnClickListener {
            try {
                pickImage.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            } catch (e: Exception) {
                status.text = "Gallery won't open. Blame the lighting."
            }
        }

        batchButton.setOnClickListener {
            if (batching) {
                cancelBatch = true
                status.text = "Stopping after this photo..."
            } else if (chopping || exporting) {
                status.text = "Busy. Wait a second, then try again."
            } else {
                try {
                    pickMany.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                } catch (e: Exception) {
                    status.text = "Batch picker won't open. Blame the lighting."
                }
            }
        }

        chopButton.setOnClickListener {
            val src = originalBitmap
            if (src == null) {
                Toast.makeText(this, "Pick a photo first.", Toast.LENGTH_SHORT).show()
            } else if (!chopping && !batching) {
                chop(src)
            }
        }

        eraseButton.setOnClickListener {
            setMode(CutoutView.Mode.ERASE)
            status.text = "Erase mode. Scrub away the junk."
        }

        restoreButton.setOnClickListener {
            setMode(CutoutView.Mode.RESTORE)
            status.text = "Restore mode. Paint the good stuff back."
        }

        undoButton.setOnClickListener {
            if (preview.undo()) {
                status.text = "Undone. Time travel works."
            } else {
                status.text = "Nothing to undo."
            }
        }

        cropButton.setOnClickListener {
            val ok = try {
                preview.autoCrop()
            } catch (e: Throwable) {
                false
            }
            status.text = if (ok) {
                "Cropped to the object."
            } else {
                "Nothing to crop. Already tight."
            }
        }

        sizeButton.setOnClickListener {
            sizeIndex = (sizeIndex + 1) % sizes.size
            updateSizeLabel()
            status.text = "Export size: " + sizeName() + "."
        }

        colorButton.setOnClickListener {
            colorIndex = (colorIndex + 1) % colorNames.size
            colorButton.text = "COLOR " + colorNames[colorIndex]
            status.text = "Outline color: " + colorNames[colorIndex] + "."
        }

        shadowButton.setOnClickListener {
            shadowMode = (shadowMode + 1) % shadowNames.size
            shadowButton.text = "SHADOW " + shadowNames[shadowMode]
            status.text = "Shadow: " + shadowNames[shadowMode] + "."
        }

        findViewById<Button>(R.id.pixelButton).setOnClickListener {
            Pixel.showDialog(this) { msg -> status.text = msg }
        }
        seeButton.setOnClickListener { seeSprite() }
        saveButton.setOnClickListener { saveSprite() }
        shareButton.setOnClickListener { shareSprite() }
        addButton.setOnClickListener { addSprite() }
        sheetButton.setOnClickListener { showSheetDialog() }

        softSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                softLabel.text = "SOFT $p"
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}

            override fun onStopTrackingTouch(s: SeekBar?) {
                preview.setSoftness(softSeek.progress)
                status.text = "Edges softened to ${softSeek.progress}."
            }
        })

        brushSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val size = 8 + p
                brushLabel.text = "BRUSH $size"
                preview.brushDp = size.toFloat()
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}

            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        lineSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                lineLabel.text = "LINE $p"
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}

            override fun onStopTrackingTouch(s: SeekBar?) {
                status.text = if (lineSeek.progress == 0) {
                    "Outline off."
                } else {
                    "Outline ${lineSeek.progress} px at export size."
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(i: Intent?) {
        if (i == null || i.action != Intent.ACTION_SEND) return
        val type = i.type ?: return
        if (!type.startsWith("image/")) return
        val uri = androidx.core.content.IntentCompat.getParcelableExtra(
            i, Intent.EXTRA_STREAM, Uri::class.java
        )
        i.action = null
        if (uri == null) {
            status.text = "Nothing arrived. Shy scissors."
            return
        }
        status.text = "Got a photo from the share sheet."
        loadImage(uri)
    }

    override fun onDestroy() {
        super.onDestroy()
        cancelBatch = true
        try {
            segmenter.close()
        } catch (e: Throwable) {
        }
    }

    private fun sizeName(): String {
        val s = sizes[sizeIndex]
        return if (s == 0) "ORIG" else s.toString()
    }

    private fun updateSizeLabel() {
        sizeButton.text = "SIZE " + sizeName()
    }

    private fun updateSheetLabel() {
        sheetButton.text = "SHEET (" + sprites.size + ")"
    }

    private fun scaleTo(src: Bitmap, side: Int): Bitmap {
        if (side <= 0) return src
        val longest = maxOf(src.width, src.height)
        if (longest == side) return src
        val k = side.toFloat() / longest
        val w = (src.width * k).toInt().coerceAtLeast(1)
        val h = (src.height * k).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    private fun buildExport(base: Bitmap, side: Int, line: Int, color: Int, shadow: Int): Bitmap {
        val scaled = scaleTo(base, side)
        val px = Pixel.apply(scaled, Pixel.block, Pixel.colors)
        val fx = Fx.apply(px, line, color, shadow)
        if (px !== scaled && px !== fx) px.recycle()
        if (scaled !== base && scaled !== fx) scaled.recycle()
        return fx
    }

    private fun recycleUnless(b: Bitmap, keep: Bitmap?) {
        if (b !== keep) b.recycle()
    }

    private fun segmentBlocking(photo: Bitmap): Bitmap? {
        val latch = CountDownLatch(1)
        var fg: Bitmap? = null
        var err: Throwable? = null
        segmenter.process(InputImage.fromBitmap(photo, 0))
            .addOnSuccessListener { result ->
                fg = result.foregroundBitmap
                latch.countDown()
            }
            .addOnFailureListener { e ->
                err = e
                latch.countDown()
            }
        if (!latch.await(120, TimeUnit.SECONDS)) {
            throw IllegalStateException("Timed out waiting for the model")
        }
        val e = err
        if (e != null) throw e
        return fg
    }

    private fun writePng(bmp: Bitmap, name: String) {
        val values = ContentValues()
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name)
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Chopchop")
        values.put(MediaStore.Images.Media.IS_PENDING, 1)
        val resolver = contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create the file")
        val stream = resolver.openOutputStream(uri)
            ?: throw IllegalStateException("Could not open the file")
        stream.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }

    private fun startBatch(uris: List<Uri>) {
        if (uris.isEmpty()) {
            status.text = "No photos picked. Shy scissors."
            return
        }
        if (batching || chopping || exporting) {
            status.text = "Busy. Wait a second, then try again."
            return
        }
        val list = ArrayList<Uri>(uris)
        val canSave = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val side = sizes[sizeIndex]
        val line = lineSeek.progress
        val color = colorValues[colorIndex]
        val shadow = shadowMode
        var room = MAX_SPRITES - sprites.size
        val stamp = System.currentTimeMillis()

        batching = true
        exporting = true
        cancelBatch = false
        batchButton.text = "STOP"
        batchProgress.max = list.size
        batchProgress.progress = 0
        batchProgress.visibility = View.VISIBLE
        status.text = "Batch of ${list.size}. Sharpening the scissors..."

        Thread {
            var done = 0
            var failed = 0
            var saved = 0
            var added = 0
            var lastError = ""

            for (i in list.indices) {
                if (cancelBatch) break
                val n = i + 1
                runOnUiThread {
                    status.text = "Chopping $n of ${list.size}... Sharpening the scissors..."
                }
                try {
                    val photo = decodeSafe(list[i])
                        ?: throw IllegalStateException("Could not read photo")
                    val fg = segmentBlocking(photo)
                    photo.recycle()
                    if (fg == null) throw IllegalStateException("No subject found")
                    val cropped = Crop.tight(fg)
                        ?: throw IllegalStateException("Nothing left after the cutout")
                    if (cropped !== fg) fg.recycle()

                    val out = buildExport(cropped, side, line, color, shadow)
                    if (canSave) {
                        writePng(out, "chopchop_batch_${stamp}_$n.png")
                        saved++
                    }

                    var sheetBmp: Bitmap? = null
                    if (room > 0) {
                        sheetBmp = if (side == 0 || side > SPRITE_CAP) {
                            buildExport(cropped, SPRITE_CAP, line, color, shadow)
                        } else {
                            out
                        }
                        room--
                        added++
                    }
                    recycleUnless(out, sheetBmp)
                    recycleUnless(cropped, sheetBmp)

                    val sb = sheetBmp
                    if (sb != null) {
                        runOnUiThread {
                            if (sprites.size < MAX_SPRITES) {
                                sprites.add(sb)
                            } else {
                                sb.recycle()
                            }
                            updateSheetLabel()
                        }
                    }
                    done++
                } catch (t: Throwable) {
                    failed++
                    lastError = t.message ?: "Unknown error"
                }
                runOnUiThread { batchProgress.progress = n }
            }

            val stopped = cancelBatch
            val d = done
            val f = failed
            val sv = saved
            val ad = added
            val err = lastError.lowercase()
            val errText = lastError

            runOnUiThread {
                batching = false
                exporting = false
                batchButton.text = "BATCH"
                batchProgress.visibility = View.GONE
                if (sprites.isNotEmpty()) sheetRow.visibility = View.VISIBLE
                updateSheetLabel()

                val sb = StringBuilder()
                sb.append(if (stopped) "Batch stopped. " else "Batch done. ")
                sb.append("$d chopped")
                if (f > 0) sb.append(", $f failed")
                sb.append(".")
                if (canSave) {
                    sb.append("\n$sv saved to Pictures/Chopchop.")
                } else {
                    sb.append("\nSaving needs Android 10+. Sprites went to the sheet only.")
                }
                sb.append("\n$ad added to the sheet.")
                if (f > 0) {
                    if (err.contains("network") || err.contains("download") ||
                        err.contains("model") || err.contains("unavailable")
                    ) {
                        sb.append("\nChop failed. Blame the lighting.\nThe model needs internet once and Google Play services.")
                    } else {
                        sb.append("\nLast error: $errText")
                    }
                }
                status.text = sb.toString()
            }
        }.start()
    }

    private fun addSprite() {
        if (exporting) return
        if (sprites.size >= MAX_SPRITES) {
            status.text = "Sheet is full ($MAX_SPRITES). Open SHEET and export or clear."
            return
        }
        val base = try {
            preview.getResult()
        } catch (t: Throwable) {
            null
        }
        if (base == null) {
            status.text = "Nothing to add. Chop something first."
            return
        }
        exporting = true
        status.text = "Packing the sprite..."
        val side = sizes[sizeIndex]
        val cap = if (side == 0 || side > SPRITE_CAP) SPRITE_CAP else side
        val line = lineSeek.progress
        val color = colorValues[colorIndex]
        val shadow = shadowMode
        Thread {
            var res: Bitmap? = null
            var msg = ""
            try {
                res = buildExport(base, cap, line, color, shadow)
            } catch (t: Throwable) {
                msg = "Add failed. Blame the lighting.\n" + (t.message ?: "Unknown error")
            }
            if (res !== base) base.recycle()
            val r = res
            runOnUiThread {
                exporting = false
                if (r == null) {
                    status.text = msg
                } else {
                    sprites.add(r)
                    updateSheetLabel()
                    status.text = "Added #${sprites.size} (${r.width} x ${r.height}). Open SHEET to export."
                }
            }
        }.start()
    }

    private fun showSheetDialog() {
        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(pad, pad, pad, pad)

        val info = TextView(this)
        info.textSize = 14f
        val cellBtn = Button(this)
        val colsBtn = Button(this)
        val saveBtn = Button(this)
        val shareBtn = Button(this)
        val clearBtn = Button(this)

        fun refresh() {
            info.text = "${sprites.size} sprite(s) collected.\nSprites are shrunk to fit a cell, never enlarged."
            cellBtn.text = "CELL " + cellSizes[cellIndex] + " px"
            colsBtn.text = "COLUMNS $sheetCols"
            saveBtn.text = "SAVE PNG + JSON"
            shareBtn.text = "SHARE PNG + JSON"
            clearBtn.text = "CLEAR ALL"
        }

        cellBtn.setOnClickListener {
            cellIndex = (cellIndex + 1) % cellSizes.size
            refresh()
        }
        colsBtn.setOnClickListener {
            sheetCols = if (sheetCols >= 8) 1 else sheetCols + 1
            refresh()
        }
        saveBtn.setOnClickListener {
            saveSheet(ArrayList(sprites), cellSizes[cellIndex], sheetCols)
        }
        shareBtn.setOnClickListener {
            shareSheet(ArrayList(sprites), cellSizes[cellIndex], sheetCols)
        }
        clearBtn.setOnClickListener {
            if (exporting) {
                status.text = "Busy. Wait a second, then clear."
            } else {
                for (b in sprites) b.recycle()
                sprites.clear()
                updateSheetLabel()
                refresh()
                status.text = "Sheet cleared."
            }
        }

        box.addView(info)
        box.addView(cellBtn)
        box.addView(colsBtn)
        box.addView(saveBtn)
        box.addView(shareBtn)
        box.addView(clearBtn)
        refresh()

        AlertDialog.Builder(this)
            .setTitle("Sprite sheet")
            .setView(box)
            .setPositiveButton("CLOSE", null)
            .show()
    }

    private fun saveSheet(list: List<Bitmap>, cell: Int, cols: Int) {
        if (exporting) return
        if (list.isEmpty()) {
            status.text = "Nothing on the sheet. Tap ADD TO SHEET first."
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            status.text = "SAVE needs Android 10 or newer. Use SHARE instead."
            return
        }
        exporting = true
        status.text = "Building the sheet..."
        Thread {
            var msg: String
            try {
                val built = Sheet.build(list, cell, cols)
                val sheet = built.first
                val json = built.second
                val stamp = System.currentTimeMillis()
                val resolver = contentResolver

                val pv = ContentValues()
                pv.put(MediaStore.MediaColumns.DISPLAY_NAME, "chopchop_sheet_$stamp.png")
                pv.put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                pv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Chopchop")
                pv.put(MediaStore.MediaColumns.IS_PENDING, 1)
                val pUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, pv)
                    ?: throw IllegalStateException("Could not create the PNG")
                val pStream = resolver.openOutputStream(pUri)
                    ?: throw IllegalStateException("Could not open the PNG")
                pStream.use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
                pv.clear()
                pv.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(pUri, pv, null, null)

                val jv = ContentValues()
                jv.put(MediaStore.MediaColumns.DISPLAY_NAME, "chopchop_sheet_$stamp.json")
                jv.put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                jv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Chopchop")
                jv.put(MediaStore.MediaColumns.IS_PENDING, 1)
                val jUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, jv)
                    ?: throw IllegalStateException("Could not create the JSON")
                val jStream = resolver.openOutputStream(jUri)
                    ?: throw IllegalStateException("Could not open the JSON")
                jStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                jv.clear()
                jv.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(jUri, jv, null, null)

                msg = "Saved ${sheet.width} x ${sheet.height} sheet.\nPNG: Pictures/Chopchop\nJSON: Download/Chopchop"
                sheet.recycle()
            } catch (t: Throwable) {
                msg = "Save failed. Blame the lighting.\n" + (t.message ?: "Unknown error")
            }
            runOnUiThread {
                exporting = false
                status.text = msg
            }
        }.start()
    }

    private fun shareSheet(list: List<Bitmap>, cell: Int, cols: Int) {
        if (exporting) return
        if (list.isEmpty()) {
            status.text = "Nothing on the sheet. Tap ADD TO SHEET first."
            return
        }
        exporting = true
        status.text = "Building the sheet..."
        Thread {
            var uris: ArrayList<Uri>? = null
            var msg: String
            try {
                val built = Sheet.build(list, cell, cols)
                val sheet = built.first
                val json = built.second
                val dir = File(cacheDir, "images")
                dir.mkdirs()
                val pngFile = File(dir, "sheet.png")
                FileOutputStream(pngFile).use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
                val jsonFile = File(dir, "sheet.json")
                jsonFile.writeText(json, Charsets.UTF_8)
                val list2 = ArrayList<Uri>()
                list2.add(FileProvider.getUriForFile(this, "$packageName.fileprovider", pngFile))
                list2.add(FileProvider.getUriForFile(this, "$packageName.fileprovider", jsonFile))
                uris = list2
                msg = "Sharing ${sheet.width} x ${sheet.height} sheet + JSON."
                sheet.recycle()
            } catch (t: Throwable) {
                msg = "Share failed. Blame the lighting.\n" + (t.message ?: "Unknown error")
            }
            runOnUiThread {
                exporting = false
                status.text = msg
                val u = uris
                if (u != null) {
                    try {
                        val send = Intent(Intent.ACTION_SEND_MULTIPLE)
                        send.type = "*/*"
                        send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, u)
                        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        startActivity(Intent.createChooser(send, "Send sheet"))
                    } catch (t: Throwable) {
                        status.text = "No app to share with."
                    }
                }
            }
        }.start()
    }

    private fun seeSprite() {
        if (exporting) return
        val base = try {
            preview.getResult()
        } catch (t: Throwable) {
            null
        }
        if (base == null) {
            status.text = "Nothing to see. Chop something first."
            return
        }
        exporting = true
        status.text = "Packing the sprite..."
        val side = sizes[sizeIndex]
        val line = lineSeek.progress
        val color = colorValues[colorIndex]
        val shadow = shadowMode
        Thread {
            var res: Bitmap? = null
            var msg = ""
            try {
                res = buildExport(base, side, line, color, shadow)
            } catch (t: Throwable) {
                msg = "Preview failed. Blame the lighting.\n" + (t.message ?: "Unknown error")
            }
            val r = res
            runOnUiThread {
                exporting = false
                if (r == null) {
                    status.text = msg
                    base.recycle()
                } else {
                    status.text = "Final look: ${r.width} x ${r.height}."
                    showDialog(r, base)
                }
            }
        }.start()
    }

    private fun showDialog(r: Bitmap, base: Bitmap) {
        val iv = ImageView(this)
        iv.setImageBitmap(r)
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        iv.setBackgroundColor(Color.parseColor("#6B7280"))
        val h = (320 * resources.displayMetrics.density).toInt()
        iv.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Final look (grey = transparent)")
            .setView(iv)
            .setPositiveButton("OK", null)
            .create()
        dialog.setOnDismissListener {
            iv.setImageDrawable(null)
            if (r !== base) r.recycle()
            base.recycle()
        }
        dialog.show()
    }

    private fun saveSprite() {
        if (exporting) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            status.text = "SAVE needs Android 10 or newer. Use SHARE instead."
            return
        }
        val base = try {
            preview.getResult()
        } catch (t: Throwable) {
            null
        }
        if (base == null) {
            status.text = "Nothing to save. Chop something first."
            return
        }
        exporting = true
        status.text = "Packing the sprite..."
        val side = sizes[sizeIndex]
        val line = lineSeek.progress
        val color = colorValues[colorIndex]
        val shadow = shadowMode
        Thread {
            var msg: String
            try {
                val out = buildExport(base, side, line, color, shadow)
                writePng(out, "chopchop_" + System.currentTimeMillis() + ".png")
                msg = "Saved ${out.width} x ${out.height} to Pictures/Chopchop."
                if (out !== base) out.recycle()
            } catch (t: Throwable) {
                msg = "Save failed. Blame the lighting.\n" + (t.message ?: "Unknown error")
            }
            base.recycle()
            runOnUiThread {
                exporting = false
                status.text = msg
            }
        }.start()
    }

    private fun shareSprite() {
        if (exporting) return
        val base = try {
            preview.getResult()
        } catch (t: Throwable) {
            null
        }
        if (base == null) {
            status.text = "Nothing to share. Chop something first."
            return
        }
        exporting = true
        status.text = "Packing the sprite..."
        val side = sizes[sizeIndex]
        val line = lineSeek.progress
        val color = colorValues[colorIndex]
        val shadow = shadowMode
        Thread {
            var uri: Uri? = null
            var msg = ""
            try {
                val out = buildExport(base, side, line, color, shadow)
                val dir = File(cacheDir, "images")
                dir.mkdirs()
                val file = File(dir, "sprite.png")
                FileOutputStream(file).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                msg = "Sharing ${out.width} x ${out.height}."
                if (out !== base) out.recycle()
            } catch (t: Throwable) {
                msg = "Share failed. Blame the lighting.\n" + (t.message ?: "Unknown error")
            }
            base.recycle()
            runOnUiThread {
                exporting = false
                status.text = msg
                val u = uri
                if (u != null) {
                    try {
                        val send = Intent(Intent.ACTION_SEND)
                        send.type = "image/png"
                        send.putExtra(Intent.EXTRA_STREAM, u)
                        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        startActivity(Intent.createChooser(send, "Send sprite"))
                    } catch (t: Throwable) {
                        status.text = "No app to share with."
                    }
                }
            }
        }.start()
    }

    private fun setMode(mode: CutoutView.Mode) {
        preview.mode = mode
        eraseButton.setBackgroundResource(
            if (mode == CutoutView.Mode.ERASE) R.drawable.bg_tool_active else R.drawable.bg_tool
        )
        restoreButton.setBackgroundResource(
            if (mode == CutoutView.Mode.RESTORE) R.drawable.bg_tool_active else R.drawable.bg_tool
        )
    }

    private fun chop(src: Bitmap) {
        chopping = true
        chopButton.alpha = 0.4f
        status.text = "Sharpening the scissors... (first chop can be slow)"
        try {
            val image = InputImage.fromBitmap(src, 0)
            segmenter.process(image)
                .addOnSuccessListener { result ->
                    val fg = result.foregroundBitmap
                    chopping = false
                    chopButton.alpha = 1f
                    if (fg == null) {
                        status.text = "Chop failed. Blame the lighting. (No subject found.)"
                    } else {
                        val ok = try {
                            preview.setCutout(fg, src)
                            true
                        } catch (t: Throwable) {
                            false
                        }
                        if (ok) {
                            hint.visibility = View.GONE
                            softSeek.progress = 0
                            brushSeek.progress = 22
                            setMode(CutoutView.Mode.ERASE)
                            toolsPanel.visibility = View.VISIBLE
                            sheetRow.visibility = View.VISIBLE
                            status.text = "Chopped. ${fg.width} x ${fg.height}. Fix mistakes with the brush."
                        } else {
                            status.text = "Chop failed. Blame the lighting. (Out of memory.)"
                        }
                    }
                }
                .addOnFailureListener { e ->
                    chopping = false
                    chopButton.alpha = 1f
                    showChopError(e)
                }
        } catch (e: Throwable) {
            chopping = false
            chopButton.alpha = 1f
            showChopError(e)
        }
    }

    private fun showChopError(e: Throwable) {
        val msg = (e.message ?: "").lowercase()
        status.text = if (msg.contains("network") ||
            msg.contains("download") ||
            msg.contains("model") ||
            msg.contains("unavailable")
        ) {
            "Chop failed. Blame the lighting.\nThe model needs internet once and Google Play services. Connect, wait a minute, try again."
        } else {
            "Chop failed. Blame the lighting.\n" + (e.message ?: "Unknown error")
        }
    }

    private fun cameraUri(): Uri {
        val dir = File(cacheDir, "images")
        dir.mkdirs()
        val file = File(dir, "photo.jpg")
        return FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
    }

    private fun loadImage(uri: Uri) {
        status.text = "Sharpening the scissors..."
        Thread {
            val bmp = try {
                decodeSafe(uri)
            } catch (e: Throwable) {
                null
            }
            runOnUiThread {
                if (bmp == null) {
                    status.text = "Chop failed. Blame the lighting."
                } else {
                    originalBitmap = bmp
                    toolsPanel.visibility = View.GONE
                    preview.setPlain(bmp)
                    hint.visibility = View.GONE
                    chopButton.alpha = 1f
                    status.text = "Loaded ${bmp.width} x ${bmp.height}. Ready to chop."
                }
            }
        }.start()
    }

    private fun decodeSafe(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        var bmp: Bitmap = contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null

        val longest = maxOf(bmp.width, bmp.height)
        if (longest > MAX_SIDE) {
            val scale = MAX_SIDE.toFloat() / longest
            val w = (bmp.width * scale).toInt().coerceAtLeast(1)
            val h = (bmp.height * scale).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
            if (scaled !== bmp) bmp.recycle()
            bmp = scaled
        }

        val orientation = contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bmp
        }
        val fixed = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
        if (fixed !== bmp) bmp.recycle()
        return fixed
    }
}
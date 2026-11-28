package com.example.chopchop

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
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

class MainActivity : ComponentActivity() {

    companion object {
        const val MAX_SIDE = 1536
    }

    private lateinit var preview: CutoutView
    private lateinit var status: TextView
    private lateinit var hint: TextView
    private lateinit var chopButton: Button
    private lateinit var toolsPanel: View
    private lateinit var eraseButton: Button
    private lateinit var restoreButton: Button
    private lateinit var undoButton: Button
    private lateinit var cropButton: Button
    private lateinit var softSeek: SeekBar
    private lateinit var brushSeek: SeekBar
    private lateinit var softLabel: TextView
    private lateinit var brushLabel: TextView

    private var originalBitmap: Bitmap? = null
    private var chopping = false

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
        eraseButton = findViewById(R.id.eraseButton)
        restoreButton = findViewById(R.id.restoreButton)
        undoButton = findViewById(R.id.undoButton)
        cropButton = findViewById(R.id.cropButton)
        softSeek = findViewById(R.id.softSeek)
        brushSeek = findViewById(R.id.brushSeek)
        softLabel = findViewById(R.id.softLabel)
        brushLabel = findViewById(R.id.brushLabel)
        val snapButton = findViewById<Button>(R.id.snapButton)
        val galleryButton = findViewById<Button>(R.id.galleryButton)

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

        chopButton.setOnClickListener {
            val src = originalBitmap
            if (src == null) {
                Toast.makeText(this, "Pick a photo first.", Toast.LENGTH_SHORT).show()
            } else if (!chopping) {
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
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            segmenter.close()
        } catch (e: Throwable) {
        }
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
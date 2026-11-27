package com.example.chopchop

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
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

    private var originalBitmap: Bitmap? = null
    private var cutoutBitmap: Bitmap? = null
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
        val snapButton = findViewById<Button>(R.id.snapButton)
        val galleryButton = findViewById<Button>(R.id.galleryButton)

        chopButton.alpha = 0.4f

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
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            segmenter.close()
        } catch (e: Throwable) {
        }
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
                        cutoutBitmap = fg
                        preview.setImage(fg, true)
                        status.text = "Chopped. ${fg.width} x ${fg.height}"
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
                    cutoutBitmap = null
                    preview.setImage(bmp, false)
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
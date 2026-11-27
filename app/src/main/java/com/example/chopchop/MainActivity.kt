package com.example.chopchop

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import java.io.File

class MainActivity : ComponentActivity() {

    companion object {
        const val MAX_SIDE = 1536
    }

    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var hint: TextView
    private lateinit var chopButton: Button
    private var currentBitmap: Bitmap? = null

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
            if (currentBitmap == null) {
                Toast.makeText(this, "Pick a photo first.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    this,
                    "Scissors not ready yet. Step 3 adds the real chop.",
                    Toast.LENGTH_SHORT
                ).show()
            }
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
                    currentBitmap = bmp
                    preview.setImageBitmap(bmp)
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
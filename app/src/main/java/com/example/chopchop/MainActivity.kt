package com.example.chopchop

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private var taps = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val status = findViewById<TextView>(R.id.status)
        val chopButton = findViewById<Button>(R.id.chopButton)

        chopButton.setOnClickListener {
            taps++
            status.text = "Chopped $taps time(s). Nothing was harmed."
            Toast.makeText(this, "Chopped.", Toast.LENGTH_SHORT).show()
        }
    }
}
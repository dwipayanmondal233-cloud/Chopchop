package com.example.chopchop

import android.app.Activity
import android.app.AlertDialog
import android.widget.ScrollView
import android.widget.TextView

object Help {

    private const val TEXT =
        "HOW TO USE\n" +
        "1. SNAP or GALLERY to load a photo.\n" +
        "2. Tap Chop!\n" +
        "3. Fix mistakes with ERASE and RESTORE.\n" +
        "4. SAVE or SHARE your sprite.\n" +
        "You can also share a photo from your Gallery to Chopchop.\n\n" +
        "HONEST LIMITS\n" +
        "- Cutouts are good, not perfect. Messy backgrounds, hair, wires and glass can fail. Use the brush.\n" +
        "- The first chop can be slow. The model may download once and needs internet and Google Play services.\n" +
        "- Photos are shrunk to 1536 px so weak phones do not run out of memory.\n" +
        "- The sprite sheet is lost when the app closes. Export first.\n\n" +
        "PROBLEMS AND FIXES\n" +
        "- Play Protect \"App blocked\": Play Store, profile, Play Protect, gear, turn off scanning, install, turn it back on.\n" +
        "- \"App not installed\" when updating: uninstall the old version first. The debug signature changes.\n" +
        "- A permission popup does not appear: another app has an overlay on top. Stop it first.\n" +
        "- Processing gets killed in the background: set Battery to Unrestricted for Chopchop.\n" +
        "- Chop failed: connect to internet once, check Google Play services, wait a minute, try again.\n\n" +
        "PRIVACY\n" +
        "Everything happens on your phone. No accounts, no uploads, no analytics.\n\n" +
        "Chopchop 1.0"

    fun show(activity: Activity) {
        val d = activity.resources.displayMetrics.density
        val pad = (16 * d).toInt()
        val tv = TextView(activity)
        tv.textSize = 13f
        tv.setPadding(pad, pad, pad, pad)
        tv.text = TEXT
        val sv = ScrollView(activity)
        sv.addView(tv)
        AlertDialog.Builder(activity)
            .setTitle("Help and fixes")
            .setView(sv)
            .setPositiveButton("CLOSE", null)
            .show()
    }
}
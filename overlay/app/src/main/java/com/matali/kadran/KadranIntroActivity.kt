package com.matali.kadran

import android.os.Bundle
import com.google.android.material.button.MaterialButton
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.activities.AbstractGBActivity

/** İlk açılışta gösterilen tanıtım ekranı. */
class KadranIntroActivity : AbstractGBActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.kadran_intro)
        supportActionBar?.hide()
        findViewById<MaterialButton>(R.id.kadran_intro_start).setOnClickListener {
            getSharedPreferences("kadran", MODE_PRIVATE).edit().putBoolean("intro_done", true).apply()
            finish()
        }
    }
}

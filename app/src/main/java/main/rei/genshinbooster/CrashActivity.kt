package com.rei.genshinbooster

import android.app.Activity
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView

class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        val trace = intent.getStringExtra("trace") ?: "(tidak ada data error)"

        val scrollView = ScrollView(this)
        val textView = TextView(this).apply {
            text = "Aplikasi Crash!\n\n$trace"
            setPadding(48, 48, 48, 48)
            textSize = 12f
            setTextIsSelectable(true)
        }
        scrollView.addView(textView)
        setContentView(scrollView)
    }
}
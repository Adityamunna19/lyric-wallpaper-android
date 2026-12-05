package com.lyricwallpaper

import android.app.Activity
import android.os.Bundle
import android.webkit.WebView

class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var bridge: WebBridge

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        setContentView(web)
        bridge = WebBridge(this, web)
        Web.setup(web) { bridge.pushAll() }
        web.addJavascriptInterface(bridge, "AndroidBridge")
        web.loadUrl("file:///android_asset/app.html")
    }

    override fun onResume() {
        super.onResume()
        bridge.start()
    }

    override fun onPause() {
        bridge.stop()
        super.onPause()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}

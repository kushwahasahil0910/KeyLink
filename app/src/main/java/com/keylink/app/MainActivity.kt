package com.keylink.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.keylink.app.ui.KeyLinkRoot

class MainActivity : ComponentActivity() {
    private val graph by lazy { Graph.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { KeyLinkRoot(graph) }
        if (savedInstanceState == null) graph.connection.autoConnect()
    }

    override fun onResume() {
        super.onResume()
        graph.connection.resume()
    }

    override fun onStop() {
        graph.discovery.stop()
        graph.scanner.stop()
        super.onStop()
    }
}

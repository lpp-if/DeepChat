package com.example.deepchat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.deepchat.ui.ChatApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val lastCrash = DeepChatApp.takeLastCrash(this)   // 崩溃报告读走即删，只弹一次
        setContent {
            ChatApp(lastCrash = lastCrash)
        }
    }
}

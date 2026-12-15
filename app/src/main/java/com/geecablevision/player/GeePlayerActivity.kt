package com.geecablevision.player

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class GeePlayerActivity:ComponentActivity() {
    companion object {
        fun launch(context:Context,url:String,title:String) {
            context.startActivity(Intent(context,GeePlayerActivity::class.java).putExtra("url",url).putExtra("title",title))
        }
    }
    private var player:ExoPlayer?=null
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val url=intent.getStringExtra("url") ?: return finish()
        val title=intent.getStringExtra("title").orEmpty()
        player=ExoPlayer.Builder(this).build().also { it.setMediaItem(MediaItem.fromUri(url)); it.prepare(); it.playWhenReady=true }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(colorScheme=darkColorScheme()) {
                Box(Modifier.fillMaxSize().background(Color.Black),contentAlignment=Alignment.Center) {
                    AndroidView(factory={ctx->PlayerView(ctx).apply { player=this@GeePlayerActivity.player; useController=true }},modifier=Modifier.fillMaxSize())
                    Text(title,color=Color.White,modifier=Modifier.align(Alignment.TopStart).padding(16.dp))
                }
            }
        }
    }
    override fun onStop(){super.onStop();player?.pause()}
    override fun onDestroy(){player?.release();player=null;super.onDestroy()}
}

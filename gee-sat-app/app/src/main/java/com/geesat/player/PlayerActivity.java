package com.geesat.player;

import android.os.Bundle;
import android.view.View;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import java.util.ArrayList;
import java.util.List;

public class PlayerActivity extends AppCompatActivity {
    private ExoPlayer player;
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        String url=getIntent().getStringExtra("url");
        if(url==null||url.isEmpty()){finish();return;}
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        PlayerView view=new PlayerView(this);view.setUseController(true);view.setBackgroundColor(0xff000000);setContentView(view);
        player=new ExoPlayer.Builder(this).build();view.setPlayer(player);ArrayList<String> urls=getIntent().getStringArrayListExtra("channel_urls");ArrayList<String> titles=getIntent().getStringArrayListExtra("channel_titles");int start=getIntent().getIntExtra("channel_index",0);if(urls!=null&&!urls.isEmpty()){List<MediaItem> items=new ArrayList<>();for(int i=0;i<urls.size();i++){MediaItem.Builder mb=new MediaItem.Builder().setUri(urls.get(i));if(titles!=null&&i<titles.size())mb.setMediaMetadata(new androidx.media3.common.MediaMetadata.Builder().setTitle(titles.get(i)).build());items.add(mb.build());}player.setMediaItems(items,Math.max(0,Math.min(start,items.size()-1)),0);}else{player.setMediaItem(MediaItem.fromUri(url));}player.prepare();player.play();
    }
    @Override protected void onStop(){super.onStop();if(player!=null){player.release();player=null;}}
}

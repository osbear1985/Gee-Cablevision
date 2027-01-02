package com.geesat.player;

import android.os.Bundle;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.widget.*;
import android.content.SharedPreferences;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.DeviceInfo;
import androidx.media3.cast.CastPlayer;
import com.google.android.gms.cast.framework.CastContext;
import com.google.android.gms.cast.framework.CastButtonFactory;
import androidx.mediarouter.app.MediaRouteButton;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import java.util.ArrayList;
import java.util.List;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PlayerActivity extends AppCompatActivity {
    private boolean fromBrowse=false;
    private boolean returnToPriorScreenAfterFavorite=false;
    private CastPlayer player;
    private PlayerView playerView;
    private ImageButton aspectButton;
    private MediaRouteButton castButton;
    private TextView liveInfoText, playbackClockText;
    private final Handler liveInfoHandler=new Handler(Looper.getMainLooper());
    private final Handler retryHandler=new Handler(Looper.getMainLooper());
    private Runnable retryPlayback=null;
    private int retryDelayMs=3000;
    private int retryChannelIndex=-1;
    private final Runnable hideLiveInfo=()->{if(liveInfoText!=null)liveInfoText.animate().alpha(0f).setDuration(450).start();if(playbackClockText!=null)playbackClockText.animate().alpha(0f).setDuration(450).start();};
    private int aspectMode=2;
    private boolean remoteLiveHlsApplied=false;
    private String originalLiveCastUrl=null;
    private final String[] aspectNames={"Best Fit","Fit Screen","Fill","16:9","4:3","Center"};
    private GestureDetector channelGestureDetector;
    private LinearLayout root, guideRows, categoryRail; private ScrollView guideScroll; private View selectedCategoryView; private int nextGuideIndex=0; private boolean loadingGuide=false;
    private int screen=0;
    private int selectedChannel=0, focusedGuideChannel=-1;
    private int previousChannelIndex=-1;
    private SharedPreferences prefs, favoritesPrefs;
    private final int BG=Color.rgb(7,14,29), PANEL=0xCC102746, BLUE=Color.rgb(30,116,207), MINT=Color.rgb(70,225,220);
    private ArrayList<String> urls,titles,groups,epgIds;
    private final ExecutorService epgExecutor=Executors.newFixedThreadPool(6);
    private volatile boolean epgFallbackStarted=false;

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        String url=getIntent().getStringExtra("url");
        fromBrowse=getIntent().getBooleanExtra("keep_existing",false);
        if((url==null||url.isEmpty())&&!fromBrowse){finish();return;}
        urls=MainActivity.liveChannelUrls; titles=MainActivity.liveChannelTitles; groups=MainActivity.liveChannelGroups; epgIds=MainActivity.liveChannelEpgIds;
        selectedChannel=getIntent().getIntExtra("channel_index",getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("last_live_channel_index",0));
        prefs=getSharedPreferences("geesat_guide_categories",MODE_PRIVATE);favoritesPrefs=getSharedPreferences("geesat_playlists",MODE_PRIVATE);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(MainActivity.sharedPlayer==null)MainActivity.sharedPlayer=new androidx.media3.exoplayer.ExoPlayer.Builder(getApplicationContext()).build();
        if(MainActivity.sharedCastPlayer==null)MainActivity.sharedCastPlayer=new CastPlayer.Builder(this).setLocalPlayer(MainActivity.sharedPlayer).build();
        player=MainActivity.sharedCastPlayer;
        player.addListener(new Player.Listener(){
            @Override public void onPlayerError(androidx.media3.common.PlaybackException error){
                if("Live TV".equals(getIntent().getStringExtra("kind")))scheduleLiveRetry(selectedChannel);
                String detail=error.getMessage()==null?"":error.getMessage();
                Throwable cause=error.getCause();
                while(cause!=null){
                    String causeText=cause.getClass().getSimpleName()+": "+String.valueOf(cause.getMessage());
                    try{
                        java.lang.reflect.Field responseField=cause.getClass().getField("responseCode");
                        int responseCode=responseField.getInt(cause);
                        causeText="HTTP "+responseCode+" — "+causeText;
                    }catch(Exception ignored){}
                    if(!causeText.trim().isEmpty())detail=detail.isEmpty()?causeText:detail+" | "+causeText;
                    cause=cause.getCause();
                }
                String requested="";
                try{
                    MediaItem failed=player.getCurrentMediaItem();
                    if(failed!=null&&failed.localConfiguration!=null){
                        android.net.Uri uri=failed.localConfiguration.uri;
                        java.util.ArrayList<String> parts=new java.util.ArrayList<>();
                        for(String part:uri.getPathSegments())parts.add(part);
                        if(parts.size()>=4&&(parts.get(0).equals("live")||parts.get(0).equals("movie")||parts.get(0).equals("series"))){
                            parts.set(1,"<user>");parts.set(2,"<password>");
                        }
                        StringBuilder safePath=new StringBuilder("/");
                        for(int i=0;i<parts.size();i++){if(i>0)safePath.append("/");safePath.append(parts.get(i));}
                        requested=" | Requested: "+uri.getScheme()+"://"+uri.getHost()+(uri.getPort()<0?"":":"+uri.getPort())+safePath;
                    }
                }catch(Exception ignored){}
                final String diagnostic=(detail.isEmpty()?"No server response details were provided.":detail)+requested;
                runOnUiThread(()->{
                    showChannelOfflineNotice();
                    return;
                });
            }
            @Override public void onPlaybackStateChanged(int state){if(state==Player.STATE_READY){retryDelayMs=3000;retryChannelIndex=selectedChannel;if(retryPlayback!=null)retryHandler.removeCallbacks(retryPlayback);}}
            @Override public void onDeviceInfoChanged(DeviceInfo deviceInfo){
                boolean remote=deviceInfo.playbackType==DeviceInfo.PLAYBACK_TYPE_REMOTE;
                if(!"Live TV".equals(getIntent().getStringExtra("kind")))return;
                MediaItem current=player.getCurrentMediaItem();
                if(current==null||current.localConfiguration==null)return;
                String currentUrl=current.localConfiguration.uri.toString();
                if(remote&&!remoteLiveHlsApplied){
                    String hls=asLiveHlsUrl(currentUrl);
                    if(hls!=null&&!hls.equals(currentUrl)){
                        originalLiveCastUrl=currentUrl;remoteLiveHlsApplied=true;
                        MediaItem.Builder replacement=liveMediaItem(hls);
                        if(current.mediaMetadata!=null)replacement.setMediaMetadata(current.mediaMetadata);
                        player.setMediaItem(replacement.build());player.prepare();player.play();
                    }
                }else if(!remote&&remoteLiveHlsApplied&&originalLiveCastUrl!=null){
                    String restore=originalLiveCastUrl;originalLiveCastUrl=null;remoteLiveHlsApplied=false;
                    MediaItem.Builder replacement=liveMediaItem(restore);
                    if(current.mediaMetadata!=null)replacement.setMediaMetadata(current.mediaMetadata);
                    player.setMediaItem(replacement.build());player.prepare();player.play();
                }
            }
        });
        playerView=new PlayerView(this);playerView.setUseController(true);playerView.setBackgroundColor(Color.BLACK);playerView.setPlayer(player);playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
        if(isLiveTvPlayback()){
            // Live TV uses dedicated channel-switch controls, not VOD seeking.
            playerView.setShowRewindButton(false);
            playerView.setShowFastForwardButton(false);
        }else{
            // Movies and series are single-item playback: keep seeking, hide item navigation.
            playerView.setShowPreviousButton(false);
            playerView.setShowNextButton(false);
            playerView.setShowRewindButton(true);
            playerView.setShowFastForwardButton(true);
        }
        channelGestureDetector=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent event){return true;}
            @Override public boolean onFling(MotionEvent start,MotionEvent end,float velocityX,float velocityY){
                float dx=end.getX()-start.getX(),dy=end.getY()-start.getY();
                if(Math.abs(dx)>90&&Math.abs(dx)>Math.abs(dy)*1.25f&&"Live TV".equals(getIntent().getStringExtra("kind"))){
                    switchLiveChannel(dx<0?1:-1);return true;
                }
                return false;
            }
        });
        playerView.setOnTouchListener((v,event)->{channelGestureDetector.onTouchEvent(event);if(event.getAction()==MotionEvent.ACTION_DOWN&&screen==0&&"Live TV".equals(getIntent().getStringExtra("kind")))showLiveInfoOverlay();return false;});
        if(!fromBrowse){
            if("Live TV".equals(getIntent().getStringExtra("kind"))&&urls!=null&&!urls.isEmpty()){
                selectedChannel=Math.max(0,Math.min(selectedChannel,urls.size()-1));
                if(!isChannelEnabled(selectedChannel))selectedChannel=findNextEnabledChannel(selectedChannel-1,1);
                if(selectedChannel>=0&&isChannelEnabled(selectedChannel)){
                    String selectedUrl=urls.get(selectedChannel);
                    MediaItem.Builder mb=liveMediaItem(selectedUrl);
                    if(titles!=null&&selectedChannel<titles.size())mb.setMediaMetadata(new androidx.media3.common.MediaMetadata.Builder().setTitle(titles.get(selectedChannel)).build());
                    player.setMediaItem(mb.build());
                }else toast("No channel categories are enabled");
            }else if(url!=null&&!url.isEmpty())player.setMediaItem(MediaItem.fromUri(url));
            player.prepare();player.play();
        }
        if(getIntent().getBooleanExtra("open_guide",false))screen=1;
        showScreen();
        loadProviderEpgFallback();
    }
    private void loadProviderEpgFallback(){
        if(epgFallbackStarted||MainActivity.epgServer==null||MainActivity.epgServer.isEmpty()||MainActivity.epgUsername==null||MainActivity.epgUsername.isEmpty()||urls==null)return;
        epgFallbackStarted=true;
        final int count=Math.min(urls.size(),120);
        for(int i=0;i<count;i++){
            final int index=i;
            epgExecutor.execute(()->{
                try{
                    String streamId=MainActivity.liveProviderStreamIds!=null&&index<MainActivity.liveProviderStreamIds.size()?MainActivity.liveProviderStreamIds.get(index):"";
                    String epgId=epgIds!=null&&index<epgIds.size()?epgIds.get(index):"";
                    if(streamId==null||streamId.isEmpty())return;
                    ArrayList<MainActivity.EpgProgram> parsed=new ArrayList<>();
                    String auth="username="+URLEncoder.encode(MainActivity.epgUsername,"UTF-8")+"&password="+URLEncoder.encode(MainActivity.epgPassword,"UTF-8");
                    String[] actions={"get_short_epg&limit=24","get_simple_data_table"};
                    for(String action:actions){
                        if(!parsed.isEmpty())break;
                        String address=MainActivity.epgServer+"/player_api.php?"+auth+"&action="+action+"&stream_id="+URLEncoder.encode(streamId,"UTF-8");
                        HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();
                        c.setConnectTimeout(8000);c.setReadTimeout(12000);c.setRequestProperty("User-Agent","GeeSat/1.0");
                        StringBuilder body=new StringBuilder();
                        try{
                            int code=c.getResponseCode();
                            if(code<200||code>=300)continue;
                            BufferedReader reader=new BufferedReader(new InputStreamReader(c.getInputStream()));
                            String line;while((line=reader.readLine())!=null)body.append(line);
                            reader.close();
                        }finally{c.disconnect();}
                        if(body.length()==0)continue;
                        JSONArray programs=null;
                        try{
                            Object response=new org.json.JSONTokener(body.toString()).nextValue();
                            if(response instanceof JSONArray)programs=(JSONArray)response;
                            else if(response instanceof JSONObject){
                                JSONObject obj=(JSONObject)response;
                                programs=obj.optJSONArray("epg_list");
                                if(programs==null)programs=obj.optJSONArray("data");
                                if(programs==null)programs=obj.optJSONArray("epg_listings");
                            }
                        }catch(Exception ignored){}
                        if(programs==null)continue;
                        for(int n=0;n<programs.length();n++){
                            JSONObject o=programs.optJSONObject(n);if(o==null)continue;
                            long start=epoch(o,"start_timestamp","start");
                            long end=epoch(o,"stop_timestamp","end");
                            if(end<=start)end=epoch(o,"end_timestamp","stop");
                            String title=decodeProviderText(o.optString("title",o.optString("name","")));
                            String description=decodeProviderText(o.optString("description",o.optString("desc","")));
                            if(start>0&&end>start&&!title.trim().isEmpty())parsed.add(new MainActivity.EpgProgram(start,end,title,description));
                        }
                    }
                    if(!parsed.isEmpty()){
                        String key=(epgId==null||epgId.isEmpty())?streamId:epgId;
                        // Playlist XMLTV is primary. Provider API data only fills channels
                        // that were not supplied by the playlist guide; never overwrite it.
                        boolean playlistHasEpg=MainActivity.epgByChannel.containsKey(key)||MainActivity.epgByChannel.containsKey(streamId);
                        if(playlistHasEpg)return;
                        java.util.Collections.sort(parsed,(x,y)->Long.compare(x.start,y.start));
                        MainActivity.epgByChannel.put(key,parsed);
                        MainActivity.epgByChannel.put(streamId,parsed);
                        runOnUiThread(()->{if(!isFinishing()&&screen!=0)showScreen();});
                    }
                }catch(Exception ignored){}
            });
        }
    }
    private String decodeProviderText(String value){
        if(value==null)return "";
        String s=value.trim();
        if(s.length()<8||s.length()%4!=0||!s.matches("[A-Za-z0-9+/]+={0,2}"))return s;
        try{
            byte[] bytes=android.util.Base64.decode(s,android.util.Base64.DEFAULT);
            String decoded=new String(bytes,java.nio.charset.StandardCharsets.UTF_8).trim();
            if(decoded.isEmpty())return s;
            int printable=0;for(int i=0;i<decoded.length();i++){char ch=decoded.charAt(i);if(!Character.isISOControl(ch)||Character.isWhitespace(ch))printable++;}
            return printable>=decoded.length()*0.85?decoded:s;
        }catch(Exception ignored){return s;}
    }
    private boolean isLiveTvPlayback(){
        if(urls==null||urls.size()<2||player==null)return false;
        MediaItem current=player.getCurrentMediaItem();
        if(current==null||current.localConfiguration==null)return false;
        String currentUrl=current.localConfiguration.uri.toString();
        for(String candidate:urls)if(candidate!=null&&candidate.equals(currentUrl))return true;
        String kind=getIntent().getStringExtra("kind");
        return kind!=null&&kind.trim().equalsIgnoreCase("Live TV");
    }
    private void scheduleLiveRetry(int channelIndex){
        if(!"Live TV".equals(getIntent().getStringExtra("kind"))||urls==null||channelIndex<0||channelIndex>=urls.size())return;
        retryChannelIndex=channelIndex;if(retryPlayback!=null)retryHandler.removeCallbacks(retryPlayback);
        retryPlayback=()->{if(isFinishing()||retryChannelIndex!=selectedChannel||urls==null||selectedChannel<0||selectedChannel>=urls.size())return;MediaItem.Builder mb=liveMediaItem(urls.get(selectedChannel));if(titles!=null&&selectedChannel<titles.size())mb.setMediaMetadata(new androidx.media3.common.MediaMetadata.Builder().setTitle(titles.get(selectedChannel)).build());player.setMediaItem(mb.build());player.prepare();player.play();retryDelayMs=Math.min(15000,retryDelayMs+2000);};
        retryHandler.postDelayed(retryPlayback,retryDelayMs);
    }
    private void persistSelectedChannel(){if(urls==null||selectedChannel<0||selectedChannel>=urls.size())return;android.content.SharedPreferences p=getSharedPreferences("geesat_playlists",MODE_PRIVATE);p.edit().putInt("last_live_channel_index",selectedChannel).putString("last_live_channel_url",urls.get(selectedChannel)).putString("last_live_channel_title",titles!=null&&selectedChannel<titles.size()?titles.get(selectedChannel):"").apply();addChannelHistory();}
    private int findNextChannelInCurrentGuideCategory(int start,int direction){
        if(urls==null||urls.isEmpty())return -1;
        for(int step=1;step<=urls.size();step++){
            int index=((start+direction*step)%urls.size()+urls.size())%urls.size();
            String category=groups!=null&&index<groups.size()?groups.get(index):"Uncategorized";
            if(!isChannelEnabled(index))continue;
            if(selectedCategory==null||"__ALL__".equals(selectedCategory))return index;
            if("__FAVORITES__".equals(selectedCategory)){if(isFavoriteChannel(index))return index;continue;}
            if("__SPORTS__".equals(selectedCategory)){if(matchesSelectedSports(index,category))return index;continue;}
            if(selectedCategory.equals(category))return index;
        }
        return -1;
    }
    private void switchLiveChannel(int direction){
        if(urls==null||urls.isEmpty())return;
        int next=findNextChannelInCurrentGuideCategory(selectedChannel,direction);
        if(next<0||next==selectedChannel){toast("__FAVORITES__".equals(selectedCategory)?"No other favorite channel is available":"No other enabled channel is available");return;}
        previousChannelIndex=selectedChannel;
        selectedChannel=next;
        if(retryPlayback!=null)retryHandler.removeCallbacks(retryPlayback);retryDelayMs=3000;persistSelectedChannel();
        String channelUrl=urls.get(next);
        MediaItem.Builder mb=liveMediaItem(channelUrl);
        if(titles!=null&&next<titles.size())mb.setMediaMetadata(new androidx.media3.common.MediaMetadata.Builder().setTitle(titles.get(next)).build());
        player.setMediaItem(mb.build());player.prepare();player.play();
        if(screen!=0)showScreen();else showLiveInfoOverlay();
    }
    private void switchToLastChannel(){
        if(urls==null||urls.isEmpty()||previousChannelIndex<0||previousChannelIndex>=urls.size()||previousChannelIndex==selectedChannel)return;
        int target=previousChannelIndex;
        previousChannelIndex=selectedChannel;
        selectedChannel=target;
        if(retryPlayback!=null)retryHandler.removeCallbacks(retryPlayback);retryDelayMs=3000;persistSelectedChannel();
        MediaItem.Builder mb=liveMediaItem(urls.get(target));
        if(titles!=null&&target<titles.size())mb.setMediaMetadata(new androidx.media3.common.MediaMetadata.Builder().setTitle(titles.get(target)).build());
        player.setMediaItem(mb.build());player.prepare();player.play();
        if(screen!=0)showScreen();else showLiveInfoOverlay();
    }
    @Override public boolean dispatchKeyEvent(android.view.KeyEvent event){
        if(event.getAction()==android.view.KeyEvent.ACTION_DOWN
                && "Live TV".equals(getIntent().getStringExtra("kind"))
                && getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==1){
            int key=event.getKeyCode();
            if(key==android.view.KeyEvent.KEYCODE_DPAD_LEFT||key==android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                    ||key==android.view.KeyEvent.KEYCODE_DPAD_UP||key==android.view.KeyEvent.KEYCODE_DPAD_DOWN){
                if(screen==0){if(event.getRepeatCount()==0){if(key==android.view.KeyEvent.KEYCODE_DPAD_LEFT)switchLiveChannel(-1);else if(key==android.view.KeyEvent.KEYCODE_DPAD_RIGHT)switchLiveChannel(1);else if(key==android.view.KeyEvent.KEYCODE_DPAD_UP){screen=1;showScreen();}else if(key==android.view.KeyEvent.KEYCODE_DPAD_DOWN){screen=2;showScreen();}}return true;}
            }
        }
        if(event.getAction()==android.view.KeyEvent.ACTION_DOWN&&screen==1&&(event.getKeyCode()==android.view.KeyEvent.KEYCODE_DPAD_CENTER||event.getKeyCode()==android.view.KeyEvent.KEYCODE_ENTER||event.getKeyCode()==android.view.KeyEvent.KEYCODE_NUMPAD_ENTER)&&event.getRepeatCount()>0){showGuideFavoriteAction();return true;}
        if(event.getAction()==android.view.KeyEvent.ACTION_DOWN&&screen==0&&"Live TV".equals(getIntent().getStringExtra("kind"))&&(event.getKeyCode()==android.view.KeyEvent.KEYCODE_DPAD_CENTER||event.getKeyCode()==android.view.KeyEvent.KEYCODE_ENTER||event.getKeyCode()==android.view.KeyEvent.KEYCODE_NUMPAD_ENTER)){showLiveInfoOverlay();return true;}
        return super.dispatchKeyEvent(event);
    }
    private long epoch(JSONObject o,String primary,String fallback){
        Object value=o.opt(primary);if(value==null||value==JSONObject.NULL)value=o.opt(fallback);if(value==null||value==JSONObject.NULL)return 0;
        try{long n=Long.parseLong(String.valueOf(value));return n<100000000000L?n*1000L:n;}catch(Exception ignored){}
        try{return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.US).parse(String.valueOf(value)).getTime();}catch(Exception ignored){return 0;}
    }
    private void detachPlayerView(){
        if(playerView!=null && playerView.getParent() instanceof android.view.ViewGroup){
            ((android.view.ViewGroup)playerView.getParent()).removeView(playerView);
        }
    }
    private TextView label(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(10,8,10,8);return t;}
    private void toast(String message){Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}

    private void showScreen(){
        android.widget.FrameLayout stage=new android.widget.FrameLayout(this);
        ImageView backdrop=new ImageView(this);backdrop.setImageResource(R.drawable.playlist_theater);backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);backdrop.setContentDescription("Gee Sat home theater background");if(screen==2&&getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==0)backdrop.setVisibility(View.GONE);stage.addView(backdrop,new android.widget.FrameLayout.LayoutParams(-1,-1));
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0x44000000);stage.addView(root,new android.widget.FrameLayout.LayoutParams(-1,-1));setContentView(stage);
        detachPlayerView();
        if(screen==2&&getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==0){
            android.widget.FrameLayout tvVideoLayer=new android.widget.FrameLayout(this);
            tvVideoLayer.setClipChildren(true);tvVideoLayer.setClipToPadding(true);
            playerView.setUseController(false);playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);tvVideoLayer.addView(playerView,new android.widget.FrameLayout.LayoutParams(-1,-1));
            stage.addView(tvVideoLayer,new android.widget.FrameLayout.LayoutParams(-1,-1));
        }
        if(screen!=0){root.bringToFront();root.setBackgroundColor(screen==2&&getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==0?Color.TRANSPARENT:0x55000000);}
        if(screen==0){
            playerView.setUseController(true);
            playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
            android.widget.FrameLayout videoStage=new android.widget.FrameLayout(this);
            videoStage.addView(playerView,new android.widget.FrameLayout.LayoutParams(-1,-1));
            castButton=null;
            if(getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==0){
                castButton=new MediaRouteButton(this);
                android.widget.FrameLayout.LayoutParams castParams=new android.widget.FrameLayout.LayoutParams(dp(48),dp(48),Gravity.BOTTOM|Gravity.RIGHT);
                castParams.setMargins(0,0,dp(24),dp(24));
                videoStage.addView(castButton,castParams);
                CastButtonFactory.setUpMediaRouteButton(getApplicationContext(),castButton);
                castButton.setAlpha(0.48f);
                castButton.setContentDescription("Cast to Google TV or Chromecast");
            }
            boolean phoneMode=getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==0;
            aspectButton=null;
            if(phoneMode){
                aspectButton=new ImageButton(this);aspectButton.setImageResource(android.R.drawable.ic_menu_crop);aspectButton.setColorFilter(0xCCFFFFFF);aspectButton.setBackgroundColor(Color.TRANSPARENT);aspectButton.setAlpha(0.48f);aspectButton.setContentDescription("Change aspect ratio");aspectButton.setPadding(10,10,10,10);
                android.widget.FrameLayout.LayoutParams aspectParams=new android.widget.FrameLayout.LayoutParams(dp(48),dp(48),Gravity.TOP|Gravity.RIGHT);aspectParams.setMargins(0,dp(24),dp(24),0);videoStage.addView(aspectButton,aspectParams);
                aspectButton.setOnClickListener(v->cycleAspectRatio());
            }
            playerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener)(visibility->{
                int controlVisibility=visibility==View.VISIBLE?View.VISIBLE:View.INVISIBLE;
                if(aspectButton!=null)aspectButton.setVisibility(controlVisibility);
                if(castButton!=null)castButton.setVisibility(controlVisibility);
            }));
            playerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener)(visibility->{int controlVisibility=visibility==View.VISIBLE?View.VISIBLE:View.INVISIBLE;if(aspectButton!=null)aspectButton.setVisibility(controlVisibility);if(castButton!=null)castButton.setVisibility(controlVisibility);}));
            root.addView(videoStage,new LinearLayout.LayoutParams(-1,-1));
            buildLiveInfoOverlay(videoStage);if(isLiveTvPlayback())showLiveInfoOverlay();
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_STABLE);return;}
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        boolean phoneMode=getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==0;
        if(screen==2&&phoneMode){
            categoryRail=new LinearLayout(this);categoryRail.setOrientation(LinearLayout.VERTICAL);categoryRail.setBackgroundColor(0x99507090);
            ScrollView categoryOnlyScroll=new ScrollView(this);categoryOnlyScroll.addView(categoryRail);
            root.addView(categoryOnlyScroll,new LinearLayout.LayoutParams(-1,0,1));
            buildCategories();
            LinearLayout phoneMenu=new LinearLayout(this);phoneMenu.setOrientation(LinearLayout.HORIZONTAL);phoneMenu.setGravity(Gravity.CENTER_VERTICAL);phoneMenu.setPadding(dp(6),dp(5),dp(6),dp(5));phoneMenu.setBackgroundColor(0xDD102036);
            root.addView(phoneMenu,new LinearLayout.LayoutParams(-1,dp(58)));
            Button mainScreen=quickButton("MAIN SCREEN");phoneMenu.addView(mainScreen,new LinearLayout.LayoutParams(0,-1,1));mainScreen.setOnClickListener(v->finish());
            Button guide=quickButton("TV GUIDE");phoneMenu.addView(guide,new LinearLayout.LayoutParams(0,-1,1));guide.setOnClickListener(v->{screen=1;showScreen();});
            Button search=quickButton("SEARCH");phoneMenu.addView(search,new LinearLayout.LayoutParams(0,-1,1));search.setOnClickListener(v->{MainActivity.returnSection="Live TV";finish();});
            Button update=quickButton("UPDATE");phoneMenu.addView(update,new LinearLayout.LayoutParams(0,-1,1));update.setOnClickListener(v->requestPlaylistRefresh());
            Button settings=quickButton("SETTINGS");phoneMenu.addView(settings,new LinearLayout.LayoutParams(0,-1,1));settings.setOnClickListener(v->openSettingsMenu());
            return;
        }
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);top.setBackgroundColor(0x99507090);root.addView(top,new LinearLayout.LayoutParams(-1,dp(170)));
        android.widget.FrameLayout preview=new android.widget.FrameLayout(this);preview.setBackgroundColor(Color.BLACK);top.addView(preview,new LinearLayout.LayoutParams(0,-1,0.26f));
        playerView.setUseController(false);playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);playerView.setBackgroundColor(Color.BLACK);android.widget.FrameLayout.LayoutParams previewVideoParams=new android.widget.FrameLayout.LayoutParams(-1,-1);preview.addView(playerView,previewVideoParams);playerView.post(()->{playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);playerView.requestLayout();});
        LinearLayout info=new LinearLayout(this);info.setOrientation(LinearLayout.VERTICAL);info.setPadding(dp(12),dp(8),dp(12),dp(8));top.addView(info,new LinearLayout.LayoutParams(0,-1,0.74f));
        String name=currentTitle();TextView selectedTitle=label(name,20,Color.WHITE);selectedTitle.setSingleLine(true);selectedTitle.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);selectedTitle.setMarqueeRepeatLimit(-1);selectedTitle.setSelected(true);info.addView(selectedTitle);MainActivity.EpgProgram program=currentProgram();
        if(program!=null){info.addView(label(time(program.start)+" – "+time(program.end),14,MINT));info.addView(label(program.title,17,Color.WHITE));ScrollView descScroll=new ScrollView(this);String description=program.description==null||program.description.trim().isEmpty()?"No program description provided by the TV provider.":program.description;TextView desc=label(description,14,0xffd4e2f2);desc.setMaxLines(8);desc.setEllipsize(null);desc.setPadding(10,2,10,4);descScroll.addView(desc);info.addView(descScroll,new LinearLayout.LayoutParams(-1,0,1));MainActivity.EpgProgram next=nextProgram(program);if(next!=null){info.addView(label("NEXT  "+time(next.start)+" – "+time(next.end)+"  "+next.title,13,MINT));}}
        else {info.addView(label("Program information unavailable",14,0xffb9c9dc));info.addView(label("Program description will appear here when supplied by your TV provider.",14,0xffd4e2f2));}
        if(screen==2){
            View spacer=new View(this);root.addView(spacer,new LinearLayout.LayoutParams(-1,0,1));
            LinearLayout menu=new LinearLayout(this);menu.setOrientation(LinearLayout.VERTICAL);menu.setPadding(dp(18),dp(12),dp(18),dp(10));menu.setBackgroundColor(0x88102036);LinearLayout.LayoutParams menuParams=new LinearLayout.LayoutParams(-1,dp(190));menuParams.gravity=Gravity.BOTTOM;menuParams.bottomMargin=dp(22);root.addView(menu,menuParams);
            LinearLayout topMenu=new LinearLayout(this);topMenu.setOrientation(LinearLayout.HORIZONTAL);menu.addView(topMenu,new LinearLayout.LayoutParams(-1,dp(58)));
            Button guide=quickButton("TV GUIDE");topMenu.addView(guide,new LinearLayout.LayoutParams(dp(150),-1));guide.setOnClickListener(v->{screen=1;showScreen();});
            LinearLayout historyBox=new LinearLayout(this);historyBox.setOrientation(LinearLayout.HORIZONTAL);ScrollView historyScroll=new ScrollView(this);historyScroll.setHorizontalScrollBarEnabled(false);historyScroll.addView(historyBox);topMenu.addView(historyScroll,new LinearLayout.LayoutParams(0,-1,1));buildChannelHistory(historyBox);
            Button clear=quickButton("CLEAR");topMenu.addView(clear,new LinearLayout.LayoutParams(dp(100),-1));clear.setOnClickListener(v->{prefs.edit().remove("channel_history").apply();screen=2;showScreen();});
            View separator=new View(this);separator.setBackgroundColor(0x8876bfff);LinearLayout.LayoutParams sep=new LinearLayout.LayoutParams(-1,dp(2));sep.topMargin=dp(10);sep.bottomMargin=dp(12);menu.addView(separator,sep);
            LinearLayout tools=new LinearLayout(this);tools.setGravity(Gravity.CENTER_VERTICAL);menu.addView(tools,new LinearLayout.LayoutParams(-1,dp(54)));
            Button search=quickButton("SEARCH");search.setTextSize(10);tools.addView(search,new LinearLayout.LayoutParams(0,-1,1));search.setOnClickListener(v->{MainActivity.returnSection="Live TV";finish();});
             Button updatePlaylists=quickButton("UPDATE");updatePlaylists.setTextSize(10);tools.addView(updatePlaylists,new LinearLayout.LayoutParams(0,-1,1));updatePlaylists.setOnClickListener(v->requestPlaylistRefresh());
             Button updateGuide=quickButton("UPDATE TV GUIDE");updateGuide.setTextSize(10);tools.addView(updateGuide,new LinearLayout.LayoutParams(0,-1,1));updateGuide.setOnClickListener(v->refreshTvGuide());
             Button settings=quickButton("SETTINGS");settings.setTextSize(10);tools.addView(settings,new LinearLayout.LayoutParams(0,-1,1));settings.setOnClickListener(v->openSettingsMenu());
        }else{
            LinearLayout guideArea=new LinearLayout(this);guideArea.setOrientation(LinearLayout.HORIZONTAL);root.addView(guideArea,new LinearLayout.LayoutParams(-1,0,1));categoryRail=new LinearLayout(this);categoryRail.setOrientation(LinearLayout.VERTICAL);categoryRail.setBackgroundColor(0x99507090);ScrollView categoryScroll=new ScrollView(this);categoryScroll.addView(categoryRail);guideArea.addView(categoryScroll,new LinearLayout.LayoutParams(dp(210),-1));LinearLayout timeline=new LinearLayout(this);timeline.setOrientation(LinearLayout.VERTICAL);guideArea.addView(timeline,new LinearLayout.LayoutParams(0,-1,1));buildCategories();buildTimeline(timeline);if(selectedCategoryView!=null)selectedCategoryView.post(()->selectedCategoryView.requestFocus());
            LinearLayout actions=new LinearLayout(this);actions.setOrientation(LinearLayout.HORIZONTAL);
            if(getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==0){
                Button fullScreen=quickButton("BACK TO FULL SCREEN");fullScreen.setOnClickListener(v->{screen=0;showScreen();});actions.addView(fullScreen,new LinearLayout.LayoutParams(0,48,1));
                Button menuButton=quickButton("MENU");menuButton.setOnClickListener(v->{screen=2;showScreen();});actions.addView(menuButton,new LinearLayout.LayoutParams(dp(100),48));
            }else{
                Button back=quickButton("MENU");back.setText("MENU");back.setTextSize(12);back.setOnClickListener(v->{screen=2;showScreen();});actions.addView(back,new LinearLayout.LayoutParams(dp(150),dp(58)));
                Button guideSettings=quickButton("SETTINGS");guideSettings.setTextSize(11);guideSettings.setOnClickListener(v->openSettingsMenu());actions.addView(guideSettings,new LinearLayout.LayoutParams(dp(180),dp(58)));
            }
            root.addView(actions,new LinearLayout.LayoutParams(-1,dp(58)));
        }
    }

    private Button quickButton(String value){Button b=new Button(this);b.setText(value);b.setTextSize(11);styleGuideAction(b);b.setAllCaps(false);return b;}
    private void buildChannelHistory(LinearLayout box){ArrayList<String> history=readChannelHistory();for(String item:history){Button b=quickButton(item);box.addView(b,new LinearLayout.LayoutParams(dp(170),-1));b.setOnClickListener(v->{int index=titles==null?-1:titles.indexOf(item);if(index>=0)playChannelAt(index);});}if(history.isEmpty()){TextView empty=label("No recent channels",13,0xffc8d8e8);empty.setGravity(Gravity.CENTER);box.addView(empty,new LinearLayout.LayoutParams(dp(140),-1));}}
    private ArrayList<String> readChannelHistory(){ArrayList<String> out=new ArrayList<>();String raw=prefs.getString("channel_history","");if(!raw.isEmpty())try{JSONArray a=new JSONArray(raw);for(int i=0;i<a.length();i++)out.add(a.optString(i));}catch(Exception ignored){}return out;}
    private void addChannelHistory(){if(titles==null||selectedChannel<0||selectedChannel>=titles.size())return;String name=titles.get(selectedChannel);ArrayList<String> h=readChannelHistory();h.remove(name);h.add(0,name);while(h.size()>10)h.remove(h.size()-1);JSONArray a=new JSONArray();for(String x:h)a.put(x);prefs.edit().putString("channel_history",a.toString()).apply();}
    private void playChannelAt(int index){if(urls==null||index<0||index>=urls.size()||!isChannelEnabled(index)){toast("That channel category is hidden");return;}selectedChannel=index;persistSelectedChannel();MediaItem.Builder mb=liveMediaItem(urls.get(index));if(titles!=null&&index<titles.size())mb.setMediaMetadata(new androidx.media3.common.MediaMetadata.Builder().setTitle(titles.get(index)).build());player.setMediaItem(mb.build());player.prepare();player.play();screen=0;showScreen();}
    private boolean isCurrentFavorite(){java.util.Set<String> f=favoritesPrefs.getStringSet("favorites",new java.util.HashSet<>());return urls!=null&&selectedChannel>=0&&selectedChannel<urls.size()&&f.contains(urls.get(selectedChannel));}
    private void toggleCurrentFavorite(){if(urls==null||selectedChannel<0||selectedChannel>=urls.size())return;java.util.HashSet<String> f=new java.util.HashSet<>(favoritesPrefs.getStringSet("favorites",new java.util.HashSet<>()));String url=urls.get(selectedChannel);if(f.contains(url)){f.remove(url);toast("Removed from favorites");}else{f.add(url);toast("Added to favorites");}favoritesPrefs.edit().putStringSet("favorites",f).apply();returnToPriorScreenAfterFavorite=true;screen=1;showScreen();}
    private void showTranslucentDialog(android.app.AlertDialog dialog){dialog.setOnShowListener(v->{if(dialog.getWindow()!=null)dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xB810243D));});dialog.show();}
    private void openMultiView(){showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle("Multi-view").setMessage("Multi-view layout is not yet wired to multiple player surfaces.").setPositiveButton("OPEN TV GUIDE",(d,w)->{screen=1;showScreen();}).setNegativeButton("CANCEL",null).create());}
    private void requestPlaylistRefresh(){showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle("Update channels / playlists").setMessage("Open the playlist manager so you can reload the saved playlist from its provider?").setNegativeButton("CANCEL",null).setPositiveButton("UPDATE",(d,w)->{MainActivity.returnSection="Live TV";Intent i=new Intent(this,MainActivity.class);i.putExtra("open_playlist_manager",true);i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);startActivity(i);finish();}).create());}
    private void refreshTvGuide(){epgFallbackStarted=false;loadProviderEpgFallback();toast("Refreshing available TV guide information…");if(screen==1)showScreen();}
    private void openParentalControls(){java.util.LinkedHashSet<String> cats=new java.util.LinkedHashSet<>();if(groups!=null)cats.addAll(groups);LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);EditText pin=new EditText(this);pin.setHint("4-digit PIN");pin.setInputType( android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);pin.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});pin.setText(prefs.getString("parental_pin",""));box.addView(pin);ScrollView sc=new ScrollView(this);LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);sc.addView(list);ArrayList<CheckBox> controls=new ArrayList<>();for(String cat:cats){CheckBox cb=new CheckBox(this);cb.setText(cat);cb.setTextColor(Color.WHITE);cb.setChecked(prefs.getBoolean("locked_"+cat,false));controls.add(cb);list.addView(cb);}box.addView(sc,new LinearLayout.LayoutParams(-1,dp(330)));showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle("Parental controls").setMessage("Select categories to lock and set a four-digit PIN.").setView(box).setNegativeButton("CANCEL",null).setPositiveButton("SAVE",(d,w)->{String value=pin.getText().toString();if(value.length()!=4){toast("Enter a 4-digit PIN");return;}SharedPreferences.Editor edit=prefs.edit().putString("parental_pin",value);int i=0;for(String cat:cats)edit.putBoolean("locked_"+cat,controls.get(i++).isChecked());edit.apply();if(urls!=null&&selectedChannel>=0&&selectedChannel<urls.size()&&!isChannelEnabled(selectedChannel)){if(player!=null)player.stop();int next=findNextEnabledChannel(selectedChannel,1);if(next>=0){selectedChannel=next;playChannelAt(next);}else{screen=1;showScreen();}}toast("Parental controls saved");}).create());}
    private void openSportsGuide(){String[] sports={"Baseball","Basketball","Football","Hockey","Soccer","Golf","Tennis","Combat Sports","Motorsports"};boolean[] checked=new boolean[sports.length];for(int i=0;i<sports.length;i++)checked[i]=prefs.getBoolean("sports_"+sports[i],false);showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle("Sports TV Guide").setMultiChoiceItems(sports,checked,(d,w,on)->checked[w]=on).setNegativeButton("CANCEL",null).setPositiveButton("SHOW GUIDE",(d,w)->{java.util.HashSet<String> selected=new java.util.HashSet<>();for(int i=0;i<sports.length;i++)if(checked[i])selected.add(sports[i]);prefs.edit().putStringSet("sports_categories",selected).apply();selectedCategory="__SPORTS__";screen=1;showScreen();}).create());}
    private void openSettingsMenu(){String[] items={"General","Login / Edit Playlist / Delete","TV Guide","Guide Appearance","Playback","Remote Control","Parental Controls","View Sports Guide"};showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle("Settings").setItems(items,(d,which)->openSettingsSection(items[which])).setNegativeButton("CLOSE",null).create());}
    private void openSettingsSection(String section){
        if("Login / Edit Playlist / Delete".equals(section)){openPlaylistPicker();return;}
        if("General".equals(section)){String[] names={"Auto start app on boot","Auto start app on wake from sleep","Turn on last channel on app start","Switch to picture-in-picture on Home","Confirm exit with second Back press"};String[] keys={"auto_start_boot","auto_start_wake","resume_last_channel","pip_on_home","confirm_exit"};LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);for(int i=0;i<names.length;i++){final String key=keys[i];Switch sw=new Switch(this);sw.setText(names[i]);sw.setTextColor(Color.WHITE);sw.setPadding(12,10,12,10);sw.setChecked(prefs.getBoolean(key,i==2));sw.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean(key,on).apply());box.addView(sw);}showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle("General").setView(box).setPositiveButton("DONE",null).create());return;}
        if("TV Guide".equals(section)){String[] names={"Update EPG on app start","Update on playlist change","Update EPG now","Clear TV guide"};showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle(section).setItems(names,(d,w)->{if(w==2)toast("Refresh the playlist to reload provider EPG.");else if(w==3){MainActivity.epgByChannel.clear();toast("TV guide cache cleared");}else{String k=w==0?"update_epg_start":"update_epg_playlist";prefs.edit().putBoolean(k,!prefs.getBoolean(k,true)).apply();}}).setNegativeButton("CLOSE",null).create());return;}
        if("Guide Appearance".equals(section)){manageCategories();return;}
        if("Playback".equals(section)){showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle(section).setItems(new String[]{"Audio / Language","Cycle aspect ratio","Retry unavailable live channels","Keep screen awake"},(d,w)->{if(w==0)showAudioTrackPicker();else if(w==1)cycleAspectRatio();else toast("This playback behavior is already controlled by the player.");}).setNegativeButton("CLOSE",null).create());return;}
        if("Remote Control".equals(section)){showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle(section).setMessage("TV mode: UP opens the channel guide. DOWN opens the quick menu. LEFT and RIGHT change channels.").setPositiveButton("OK",null).create());return;}
        if("Parental Controls".equals(section)){openParentalControls();return;}
        if("View Sports Guide".equals(section))openSportsGuide();
    }

    private String asLiveHlsUrl(String source){
        try{
            android.net.Uri uri=android.net.Uri.parse(source);
            String path=uri.getPath();
            if(path==null)return null;
            String lower=path.toLowerCase(Locale.ROOT);
            if(!lower.endsWith(".ts"))return null;
            String hlsPath=path.substring(0,path.length()-3)+".m3u8";
            return uri.buildUpon().path(hlsPath).build().toString();
        }catch(Exception ignored){return null;}
    }
    private MediaItem.Builder liveMediaItem(String url){
        MediaItem.Builder builder=new MediaItem.Builder().setUri(url);
        String path="";
        try{path=android.net.Uri.parse(url).getPath();}catch(Exception ignored){}
        if(path!=null){
            String lower=path.toLowerCase(Locale.ROOT);
            if(lower.endsWith(".m3u8"))builder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8);
            else if(lower.endsWith(".mpd"))builder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_MPD);
        }
        return builder;
    }
    private void buildLiveInfoOverlay(android.widget.FrameLayout stage){
        liveInfoText=new TextView(this);
        liveInfoText.setTextColor(Color.WHITE);liveInfoText.setTextSize(15f);
        liveInfoText.setPadding(dp(22),dp(14),dp(22),dp(14));
        liveInfoText.setMaxLines(5);liveInfoText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==1)liveInfoText.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x88000000,0xAA000000}));else liveInfoText.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xD9000000,0xE6000000}));
        liveInfoText.setClickable(false);liveInfoText.setFocusable(false);liveInfoText.setAlpha(0f);
        android.widget.FrameLayout.LayoutParams lp=new android.widget.FrameLayout.LayoutParams(-1,dp(154),Gravity.BOTTOM);
        stage.addView(liveInfoText,lp);
        liveInfoText.bringToFront();
        playbackClockText=new TextView(this);playbackClockText.setTextColor(Color.WHITE);playbackClockText.setTextSize(18);playbackClockText.setTypeface(null,1);playbackClockText.setPadding(dp(12),dp(8),dp(18),dp(8));playbackClockText.setBackgroundColor(getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==1?0x88000000:0x66000000);
        android.widget.FrameLayout.LayoutParams clockLp=new android.widget.FrameLayout.LayoutParams(-2,dp(42),Gravity.TOP|Gravity.RIGHT);stage.addView(playbackClockText,clockLp);playbackClockText.setAlpha(0f);playbackClockText.bringToFront();updatePlaybackClock();
    }
    private void updatePlaybackClock(){if(playbackClockText==null)return;playbackClockText.setText(new SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date()));playbackClockText.postDelayed(()->updatePlaybackClock(),30000);}
    private String currentPlaybackTitle(){try{MediaItem item=player.getCurrentMediaItem();if(item!=null&&item.mediaMetadata!=null&&item.mediaMetadata.title!=null)return item.mediaMetadata.title.toString();}catch(Exception ignored){}return currentTitle();}
    private void showChannelOfflineNotice(){
        if(liveInfoText==null)return;
        liveInfoHandler.removeCallbacks(hideLiveInfo);
        String kind=getIntent().getStringExtra("kind");String action="Live TV".equals(kind)?"Use LEFT or RIGHT to try another channel, or DOWN to open the TV guide.":"Press BACK to return to the list and choose another item.";liveInfoText.setText(("Live TV".equals(kind)?"CHANNEL OFFLINE":"CONTENT UNAVAILABLE")+"\n"+currentPlaybackTitle()+" is unavailable right now.\n"+action);
        liveInfoText.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xE6000000,0xF0000000}));
        liveInfoText.setAlpha(1f);
        liveInfoHandler.postDelayed(hideLiveInfo,8000);
    }
    private void showLiveInfoOverlay(){
        if(liveInfoText==null)return;
        liveInfoHandler.removeCallbacks(hideLiveInfo);
        String kind=getIntent().getStringExtra("kind");MainActivity.EpgProgram program="Live TV".equals(kind)?currentProgram():null;
        StringBuilder info=new StringBuilder(currentPlaybackTitle());
        if(program!=null){
            info.append("\n").append(time(program.start)).append(" – ").append(time(program.end)).append("   NOW");
            info.append("\n").append(program.title);
            if(program.description!=null&&!program.description.trim().isEmpty())info.append("\n").append(program.description.trim());
            MainActivity.EpgProgram next=nextProgram(program);
            if(next!=null)info.append("\nNEXT  ").append(time(next.start)).append("  ").append(next.title);
        }else if("Live TV".equals(kind))info.append("\nProgram information unavailable");
        else info.append("\nPlayback information");
        liveInfoText.setText(info.toString());
        liveInfoText.setAlpha(1f);
        if(playbackClockText!=null){updatePlaybackClock();playbackClockText.setAlpha(1f);playbackClockText.bringToFront();}
        liveInfoHandler.postDelayed(hideLiveInfo,6000);
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private void showAudioTrackPicker(){
        // Read and apply audio overrides on the local ExoPlayer. CastPlayer can
        // expose remote track metadata for some VOD items but cannot reliably
        // apply local TrackSelectionOverrides to every receiver/stream.
        androidx.media3.common.Player audioPlayer=player;
        try{
            if(MainActivity.sharedPlayer!=null
                    && player.getDeviceInfo().playbackType!=androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE){
                audioPlayer=MainActivity.sharedPlayer;
            }
        }catch(Exception ignored){
            if(MainActivity.sharedPlayer!=null)audioPlayer=MainActivity.sharedPlayer;
        }
        androidx.media3.common.Tracks tracks=audioPlayer.getCurrentTracks();
        ArrayList<String> labels=new ArrayList<>();ArrayList<androidx.media3.common.TrackSelectionOverride> overrides=new ArrayList<>();
        labels.add("AUTO / DEFAULT");overrides.add(null);
        for(androidx.media3.common.Tracks.Group group:tracks.getGroups()){
            if(group.getType()!=androidx.media3.common.C.TRACK_TYPE_AUDIO)continue;
            androidx.media3.common.TrackGroup mediaGroup=group.getMediaTrackGroup();
            for(int i=0;i<group.length;i++){
                androidx.media3.common.Format format=group.getTrackFormat(i);
                String language=format.language==null||format.language.isEmpty()||format.language.equals("und")?"Unknown language":new java.util.Locale(format.language).getDisplayLanguage();
                String label=language;
                if(format.label!=null&&!format.label.trim().isEmpty()&&!format.label.equalsIgnoreCase(language))label+=" — "+format.label;
                if(format.channelCount>0)label+=" ("+format.channelCount+" ch)";
                labels.add(label);overrides.add(new androidx.media3.common.TrackSelectionOverride(mediaGroup,i));
            }
        }
        if(labels.size()==1){showTranslucentAudioMessage("No alternate audio tracks are available for this stream.");return;}
        int selected=0;
        for(int i=1;i<overrides.size();i++)if(overrides.get(i)!=null&&audioPlayer.getTrackSelectionParameters().overrides.containsValue(overrides.get(i))){selected=i;break;}
        final androidx.media3.common.Player target=audioPlayer;
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("AUDIO / LANGUAGE").setSingleChoiceItems(labels.toArray(new String[0]),selected,(dialog,which)->{
            try{
                androidx.media3.common.TrackSelectionParameters.Builder builder=target.getTrackSelectionParameters().buildUpon().clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_AUDIO);
                if(overrides.get(which)!=null)builder.addOverride(overrides.get(which));
                // Track changes can briefly reconfigure the audio renderer,
                // especially when moving between stereo and 5.1 formats. Keep
                // the current play intent so TV playback does not remain paused.
                boolean resumeAfterSwitch=target.getPlayWhenReady();
                target.setTrackSelectionParameters(builder.build());
                if(resumeAfterSwitch)target.play();
                dialog.dismiss();toast("Audio: "+labels.get(which));
            }catch(Exception error){toast("This audio track could not be selected on this stream.");}
        }).setNegativeButton("CLOSE",null).show();
    }
    private void showTranslucentAudioMessage(String message){new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("AUDIO / LANGUAGE").setMessage(message).setPositiveButton("OK",null).show();}
    private void cycleAspectRatio(){
        aspectMode=(aspectMode+1)%aspectNames.length;
        View content=playerView.findViewById(androidx.media3.ui.R.id.exo_content_frame);
        if(content instanceof AspectRatioFrameLayout){
            AspectRatioFrameLayout frame=(AspectRatioFrameLayout)content;
            frame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
            if(aspectMode==0){frame.setAspectRatio(0f);frame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);}
            else if(aspectMode==1){frame.setAspectRatio(0f);frame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH);}
            else if(aspectMode==2){frame.setAspectRatio(0f);frame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);}
            else if(aspectMode==3){frame.setAspectRatio(16f/9f);}
            else if(aspectMode==4){frame.setAspectRatio(4f/3f);}
            else {frame.setAspectRatio(0f);frame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);}
        }
        if(aspectButton!=null)aspectButton.setContentDescription("Aspect ratio: "+aspectNames[aspectMode]);
        Toast.makeText(this,aspectNames[aspectMode],Toast.LENGTH_SHORT).show();
    }
    private void openContentPicker(){String[] choices={"Live TV","Movies","Series","Favorites"};showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle("Go to content").setItems(choices,(d,which)->{MainActivity.returnSection=choices[which]; finish();}).setNegativeButton("Cancel",null).create());}
    private void returnToSection(String section){MainActivity.returnSection=section;finish();}
    private void selectGuideCategory(String key){selectedCategory=key.equals("__ALL__")?null:key;showScreen();}
    private void showGuideFavoriteAction(){if(focusedGuideChannel>=0)selectedChannel=focusedGuideChannel;if(selectedChannel<0||urls==null||selectedChannel>=urls.size())return;boolean saved=isCurrentFavorite();showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle(currentTitle()).setItems(new String[]{saved?"Remove from Favorites":"Add to Favorites"},(d,w)->toggleCurrentFavorite()).create());}
    private void buildCategories(){
        java.util.LinkedHashSet<String> unique=new java.util.LinkedHashSet<>();if(groups!=null)unique.addAll(groups);
        addGuideCategory("★ FAVORITES","__FAVORITES__");if(prefs.getBoolean("show_all_channels",true))addGuideCategory("ALL CHANNELS","__ALL__");
        for(String g:unique)if(isEnabled(g))addGuideCategory(g,g);
    }
    private void addGuideCategory(String title,String key){
        TextView t=label(title,12,Color.WHITE);t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);t.setPadding(18,8,14,8);t.setFocusable(true);t.setFocusableInTouchMode(true);t.setClickable(true);boolean active=(selectedCategory==null&&key.equals("__ALL__"))||(selectedCategory!=null&&selectedCategory.equals(key));t.setSelected(active);t.setBackground(makeBorder(active?0xDD0879B9:0x99707070));if(active)selectedCategoryView=t;t.setOnFocusChangeListener((v,focused)->t.setBackground(makeBorder(focused||t.isSelected()?0xDD0879B9:0x99707070)));categoryRail.addView(t,new LinearLayout.LayoutParams(-1,54));t.setOnClickListener(v->{if(prefs.getBoolean("locked_"+key,false)){EditText entry=new EditText(this);entry.setInputType( android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle("Category locked").setMessage("Enter parental PIN to unlock this category.").setView(entry).setNegativeButton("CANCEL",null).setPositiveButton("UNLOCK",(d,w)->{if(prefs.getString("parental_pin","").equals(entry.getText().toString())){prefs.edit().putBoolean("locked_"+key,false).apply();selectGuideCategory(key);}else toast("Incorrect PIN");}).create());return;}selectGuideCategory(key);showScreen();});
    }
    private String selectedCategory=null;
    private long guideStart(){long now=System.currentTimeMillis();long half=30L*60L*1000L;return (now/half)*half;}
    private void buildTimeHeader(LinearLayout timeline){
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);header.setBackgroundColor(0xff263f5e);
        TextView date=label(new SimpleDateFormat("EEE, MMM d",Locale.getDefault()).format(new Date()),12,0xff4cbaff);date.setGravity(Gravity.CENTER_VERTICAL|Gravity.CENTER_HORIZONTAL);header.addView(date,new LinearLayout.LayoutParams(dp(100),-1));
        long start=guideStart();for(int j=0;j<6;j++){TextView hour=label(time(start+j*30L*60L*1000L),12,Color.WHITE);hour.setSingleLine(true);hour.setGravity(Gravity.CENTER);hour.setPadding(2,4,2,4);hour.setBackground(makeBorder(0xAA686868));header.addView(hour,new LinearLayout.LayoutParams(0,-1,1));}
        timeline.addView(header,new LinearLayout.LayoutParams(-1,48));
    }
    private android.graphics.drawable.Drawable makeBorder(int color){android.graphics.drawable.GradientDrawable d=new android.graphics.drawable.GradientDrawable();d.setColor(color);d.setStroke(1,0xff3977a8);return d;}
    private void buildTimeline(LinearLayout timeline){
        buildTimeHeader(timeline);guideScroll=new ScrollView(this);guideScroll.setFillViewport(false);
        guideRows=new LinearLayout(this);guideRows.setOrientation(LinearLayout.VERTICAL);guideScroll.addView(guideRows);
        timeline.addView(guideScroll,new LinearLayout.LayoutParams(-1,0,1));
        nextGuideIndex=0;appendGuideRows(70);
        guideScroll.setOnScrollChangeListener((View v,int sx,int sy,int ox,int oy)->{
            if(!loadingGuide&&sy+guideScroll.getHeight()>=guideRows.getHeight()-240&&nextGuideIndex<(urls==null?0:urls.size()))appendGuideRows(50);
        });
    }
    private void appendGuideRows(int amount){
        if(loadingGuide||guideRows==null||urls==null)return;loadingGuide=true;int added=0;
        while(nextGuideIndex<urls.size()&&added<amount){
            int i=nextGuideIndex++;String g=groups!=null&&i<groups.size()?groups.get(i):"Uncategorized";
            if(!isEnabled(g)||prefs.getBoolean("locked_"+g,false)||(selectedCategory!=null&&selectedCategory.equals("__FAVORITES__")&&!isFavoriteChannel(i))||(selectedCategory!=null&&selectedCategory.equals("__SPORTS__")&&!matchesSelectedSports(i,g))||(selectedCategory!=null&&!selectedCategory.equals("__FAVORITES__")&&!selectedCategory.equals("__SPORTS__")&&!selectedCategory.equals(g)))continue;
            final int index=i;LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setBackground(makeBorder(i==selectedChannel?0xBB777777:0x99707070));guideRows.addView(row,new LinearLayout.LayoutParams(-1,dp(62)));
            TextView number=label(String.valueOf(i+1),14,MINT);number.setGravity(Gravity.CENTER);row.addView(number,new LinearLayout.LayoutParams(dp(25),-1));
            TextView ch=label(titles!=null&&i<titles.size()?titles.get(i):"Channel "+(i+1),12,Color.WHITE);ch.setSingleLine(true);ch.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);ch.setMarqueeRepeatLimit(-1);ch.setSelected(true);row.addView(ch,new LinearLayout.LayoutParams(dp(75),-1));
            LinearLayout events=new LinearLayout(this);events.setOrientation(LinearLayout.HORIZONTAL);row.addView(events,new LinearLayout.LayoutParams(0,-1,1));
            ArrayList<MainActivity.EpgProgram> list=findEpgForChannel(i);
            long windowStart=guideStart(),windowEnd=windowStart+3L*60L*60L*1000L,cursor=windowStart;
            if(list!=null){for(MainActivity.EpgProgram p:list){if(p.end<=windowStart||p.start>=windowEnd)continue;long ps=Math.max(windowStart,p.start),pe=Math.min(windowEnd,p.end);if(ps>cursor)addEvent(events,"",ps-cursor);addEvent(events,p.title,Math.max(1,pe-ps));cursor=Math.max(cursor,pe);}}
            if(cursor<windowEnd)addEvent(events,list==null?"No guide data":"",windowEnd-cursor);
            row.setFocusable(true);row.setFocusableInTouchMode(true);row.setClickable(true);row.setBackground(makeBorder(i==selectedChannel?0xBB777777:0x99707070));row.setOnFocusChangeListener((v,focused)->{if(focused)focusedGuideChannel=index;row.setBackground(makeBorder(focused?0xDD0879B9:(i==selectedChannel?0xBB777777:0x99707070)));});row.setOnLongClickListener(v->{selectedChannel=index;showGuideFavoriteAction();return true;});row.setOnClickListener(v->{if(index!=selectedChannel)previousChannelIndex=selectedChannel;selectedChannel=index;if(retryPlayback!=null)retryHandler.removeCallbacks(retryPlayback);retryDelayMs=3000;persistSelectedChannel();if(urls!=null&&index>=0&&index<urls.size()){String channelUrl=urls.get(index);MediaItem.Builder mb=liveMediaItem(channelUrl);if(titles!=null&&index<titles.size())mb.setMediaMetadata(new androidx.media3.common.MediaMetadata.Builder().setTitle(titles.get(index)).build());player.setMediaItem(mb.build());player.prepare();player.play();}screen=0;showScreen();});added++;
        }
        loadingGuide=false;
    }
    private void addEvent(LinearLayout events,String title,long duration){
        TextView box=label(title,13,0xffe4f1ff);box.setSingleLine(true);box.setEllipsize(android.text.TextUtils.TruncateAt.END);box.setGravity(Gravity.CENTER_VERTICAL);box.setBackground(makeBorder(0x99707070));
        float weight=(float)duration/(30f*60f*1000f);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,Math.max(0.05f,weight));lp.setMargins(1,1,1,1);events.addView(box,lp);
    }
    private boolean isEnabled(String category){return prefs.getBoolean(category,true);}
    private boolean isChannelEnabled(int index){if(urls==null||index<0||index>=urls.size())return false;String category=groups!=null&&index<groups.size()?groups.get(index):"Uncategorized";return isEnabled(category)&&!prefs.getBoolean("locked_"+category,false);}
    private int findNextEnabledChannel(int start,int direction){if(urls==null||urls.isEmpty())return -1;int count=urls.size();for(int step=1;step<=count;step++){int index=((start+direction*step)%count+count)%count;if(isChannelEnabled(index))return index;}return -1;}
    private boolean matchesSelectedSports(int index,String group){String name=titles!=null&&index<titles.size()?titles.get(index):"";String value=(name+" "+group).toLowerCase(Locale.ROOT);java.util.Set<String> selected=prefs.getStringSet("sports_categories",new java.util.HashSet<>());for(String s:selected){String k=s.toLowerCase(Locale.ROOT);if(value.contains(k)||("combat sports".equals(k)&&(value.contains("ufc")||value.contains("boxing")||value.contains("wrestling")))||("motorsports".equals(k)&&(value.contains("racing")||value.contains("motor"))))return true;}return false;}
    private boolean isFavoriteChannel(int index){return urls!=null&&index>=0&&index<urls.size()&&favoritesPrefs.getStringSet("favorites",new java.util.HashSet<>()).contains(urls.get(index));}
    private void manageCategories(){
        java.util.LinkedHashSet<String> unique=new java.util.LinkedHashSet<>();if(groups!=null)unique.addAll(groups);
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bulk=new LinearLayout(this);bulk.setOrientation(LinearLayout.HORIZONTAL);ArrayList<CheckBox> controls=new ArrayList<>();
        boolean tvMode=getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==1;
         if(tvMode){TextView help=label("Choose the categories you want visible in the TV guide.",13,0xffd4e2f2);help.setPadding(10,6,10,10);box.addView(help);}
         Button all=new Button(this);all.setText(tvMode?"SELECT ALL CATEGORIES":"SELECT ALL");styleGuideAction(all);Button none=new Button(this);none.setText(tvMode?"UNSELECT ALL CATEGORIES":"UNSELECT ALL");styleGuideAction(none);all.setTextSize(tvMode?12:14);none.setTextSize(tvMode?12:14);
         bulk.addView(all,new LinearLayout.LayoutParams(0,tvMode?dp(62):48,1));bulk.addView(none,new LinearLayout.LayoutParams(0,tvMode?dp(62):48,1));box.addView(bulk);
        ScrollView sc=new ScrollView(this);LinearLayout items=new LinearLayout(this);items.setOrientation(LinearLayout.VERTICAL);sc.addView(items);box.addView(sc,new LinearLayout.LayoutParams(-1,480));
        CheckBox allChannels=new CheckBox(this);allChannels.setText(tvMode?"ALL CHANNELS — show every channel":"ALL CHANNELS");allChannels.setTextColor(Color.WHITE);allChannels.setChecked(prefs.getBoolean("show_all_channels",true));items.addView(allChannels);allChannels.setOnCheckedChangeListener((v,checked)->prefs.edit().putBoolean("show_all_channels",checked).apply());
         if(tvMode){TextView allHint=label("Turn this on to include the All Channels category in the guide.",12,0xffb9c9dc);allHint.setPadding(dp(34),0,dp(8),dp(8));items.addView(allHint);}
        for(String g:unique){CheckBox cb=new CheckBox(this);cb.setText(g);cb.setTextColor(Color.WHITE);cb.setChecked(isEnabled(g));controls.add(cb);items.addView(cb);cb.setOnCheckedChangeListener((v,checked)->prefs.edit().putBoolean(g,checked).apply());}
        all.setOnClickListener(v->{for(CheckBox cb:controls)cb.setChecked(true);});none.setOnClickListener(v->{for(CheckBox cb:controls)cb.setChecked(false);});
        showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle("Show or hide categories").setView(box).setPositiveButton("Done",(d,w)->{selectedCategory=null;showScreen();}).create());
    }
    private void styleGuideAction(Button button){
        button.setTextColor(Color.WHITE);button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff1765a8));button.setFocusable(true);button.setFocusableInTouchMode(true);
        button.setOnFocusChangeListener((v,focused)->{button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(focused?0xff00cfe8:0xff1765a8));button.setTextColor(focused?0xff06172a:Color.WHITE);});
    }
    private void openPlaylistPicker(){
        SharedPreferences saved=getSharedPreferences("geesat_playlists",MODE_PRIVATE);JSONArray items;try{items=new JSONArray(saved.getString("items","[]"));}catch(Exception e){items=new JSONArray();}
        String[] choices=new String[items.length()+1];choices[0]="OPEN PLAYLIST MANAGER";
        for(int i=0;i<items.length();i++){JSONObject item=items.optJSONObject(i);choices[i+1]=item==null?"Playlist "+(i+1):item.optString("name","Playlist "+(i+1));}
        showTranslucentDialog(new android.app.AlertDialog.Builder(this).setTitle("Switch playlist").setItems(choices,(dialog,which)->{Intent intent=new Intent(this,MainActivity.class);if(which>0)intent.putExtra("open_playlist_name",choices[which]);else intent.putExtra("open_playlist_manager",true);startActivity(intent);finish();}).setNegativeButton("Cancel",null).create());
    }
    private ArrayList<MainActivity.EpgProgram> findEpgForChannel(int index){
        if(index<0)return null;
        if(epgIds!=null&&index<epgIds.size()){ArrayList<MainActivity.EpgProgram> found=findEpgById(epgIds.get(index));if(found!=null)return found;}
        if(MainActivity.liveProviderStreamIds!=null&&index<MainActivity.liveProviderStreamIds.size()){ArrayList<MainActivity.EpgProgram> found=findEpgById(MainActivity.liveProviderStreamIds.get(index));if(found!=null)return found;}
        if(MainActivity.liveChannelEpgNames!=null&&index<MainActivity.liveChannelEpgNames.size()){ArrayList<MainActivity.EpgProgram> found=findEpgByName(MainActivity.liveChannelEpgNames.get(index));if(found!=null)return found;}
        if(titles!=null&&index<titles.size())return findEpgByName(titles.get(index));
        return null;
    }
    private ArrayList<MainActivity.EpgProgram> selectedEpgList(){
        return findEpgForChannel(selectedChannel);
    }
    private ArrayList<MainActivity.EpgProgram> findEpgById(String value){
        if(value==null||value.trim().isEmpty())return null;
        String wanted=value.trim();
        ArrayList<MainActivity.EpgProgram> found=MainActivity.epgByChannel.get(wanted);
        if(found!=null&&!found.isEmpty())return found;
        for(java.util.Map.Entry<String,ArrayList<MainActivity.EpgProgram>> entry:MainActivity.epgByChannel.entrySet()){
            if(entry.getKey()!=null&&entry.getKey().trim().equalsIgnoreCase(wanted)&&entry.getValue()!=null&&!entry.getValue().isEmpty())return entry.getValue();
        }
        return null;
    }
    private ArrayList<MainActivity.EpgProgram> findEpgByName(String value){
        if(value==null||value.trim().isEmpty())return null;
        String normalized=value.toLowerCase(Locale.ROOT).replaceAll("\\[[^]]*\\]","").replaceAll("[^a-z0-9]+"," ").trim().replaceAll("\\s+"," ");
        if(normalized.isEmpty())return null;
        ArrayList<MainActivity.EpgProgram> found=MainActivity.epgByChannel.get("name:"+normalized);
        if(found!=null&&!found.isEmpty())return found;
        for(java.util.Map.Entry<String,ArrayList<MainActivity.EpgProgram>> entry:MainActivity.epgByChannel.entrySet()){
            if(entry.getKey()!=null&&entry.getKey().startsWith("name:")){
                String candidate=entry.getKey().substring(5).toLowerCase(Locale.ROOT).replaceAll("\\[[^]]*\\]","").replaceAll("[^a-z0-9]+"," ").trim().replaceAll("\\s+"," ");
                boolean related=candidate.equals(normalized)||candidate.endsWith(" "+normalized)||normalized.endsWith(" "+candidate);
                if(related&&entry.getValue()!=null&&!entry.getValue().isEmpty())return entry.getValue();
            }
        }
        return null;
    }
    private MainActivity.EpgProgram currentProgram(){ArrayList<MainActivity.EpgProgram> list=selectedEpgList();if(list==null)return null;long now=System.currentTimeMillis();for(MainActivity.EpgProgram p:list)if(p.start<=now&&p.end>now)return p;return null;}
    private MainActivity.EpgProgram nextProgram(MainActivity.EpgProgram current){if(current==null)return null;ArrayList<MainActivity.EpgProgram> list=selectedEpgList();if(list==null)return null;MainActivity.EpgProgram best=null;for(MainActivity.EpgProgram p:list)if(p.start>=current.end&&(best==null||p.start<best.start))best=p;return best;}
    private MainActivity.EpgProgram programFor(String id){if(id==null||id.isEmpty())return null;ArrayList<MainActivity.EpgProgram> list=MainActivity.epgByChannel.get(id);if(list==null)return null;long now=System.currentTimeMillis();for(MainActivity.EpgProgram p:list)if(p.start<=now&&p.end>now)return p;return null;}
    private String currentTitle(){return titles!=null&&selectedChannel<titles.size()?titles.get(selectedChannel):"Live TV";}
    private String time(long t){return new SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date(t));}
    @Override public void onBackPressed(){
        boolean phoneMode=getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==0;
        if(phoneMode){
            // Mobile Back: full-screen -> guide -> existing browse screen.
            if(screen==0){screen=1;showScreen();return;}
            if(screen==1){if(fromBrowse){favoritesPrefs.edit().putBoolean("return_from_player",true).apply();finish();return;}screen=0;showScreen();return;}
            if(screen==2){screen=1;showScreen();return;}
        }
        String kind=getIntent().getStringExtra("kind");
        if(returnToPriorScreenAfterFavorite){returnToPriorScreenAfterFavorite=false;screen=2;showScreen();return;}
        if(kind!=null&&!"Live TV".equals(kind)){favoritesPrefs.edit().putBoolean("return_from_player",true).apply();finish();return;}
        boolean tvMode=getSharedPreferences("geesat_playlists",MODE_PRIVATE).getInt("device_mode",0)==1;
        if(tvMode&&(screen==1||screen==2)){favoritesPrefs.edit().putBoolean("return_from_player",true).apply();finish();return;}
        if(screen==0){screen=1;showScreen();return;}
        if(screen==1){screen=2;showScreen();return;}
        if(fromBrowse){finish();return;}
        screen=1;showScreen();
    }
    @Override protected void onDestroy(){liveInfoHandler.removeCallbacks(hideLiveInfo);if(retryPlayback!=null)retryHandler.removeCallbacks(retryPlayback);epgExecutor.shutdownNow();super.onDestroy();}
    private void stopAllPlayback(){
        try{if(MainActivity.sharedCastPlayer!=null){MainActivity.sharedCastPlayer.pause();MainActivity.sharedCastPlayer.stop();}}catch(Exception ignored){}
        try{if(MainActivity.sharedPlayer!=null){MainActivity.sharedPlayer.pause();MainActivity.sharedPlayer.stop();}}catch(Exception ignored){}
    }
    @Override public void onUserLeaveHint(){stopAllPlayback();super.onUserLeaveHint();}
    @Override protected void onStop(){super.onStop();}
}

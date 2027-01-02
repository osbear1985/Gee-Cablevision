package com.geesat.player;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.ImageView;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.KeyEvent;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.io.StringReader;
import java.io.InputStream;
import java.io.BufferedInputStream;
import java.util.zip.GZIPInputStream;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    public static ExoPlayer sharedPlayer;
    public static androidx.media3.cast.CastPlayer sharedCastPlayer;
    private PlayerView browsePlayerView;
    private LinearLayout browsePanel;
    private int browsePreviewHeight=280;
    private TextView browseEpgSummary;
    private Runnable browseRefresh;
    static class EpgProgram { long start,end; String title,description; EpgProgram(long s,long e,String t,String d){start=s;end=e;title=t;description=d;} }
    public static java.util.HashMap<String,ArrayList<EpgProgram>> epgByChannel=new java.util.HashMap<>();
    public static ArrayList<String> liveChannelUrls=new ArrayList<>();
    public static ArrayList<String> liveChannelTitles=new ArrayList<>();
    public static ArrayList<String> liveChannelGroups=new ArrayList<>();
    public static ArrayList<String> liveChannelEpgIds=new ArrayList<>();
    public static ArrayList<String> liveChannelEpgNames=new ArrayList<>();
    public static ArrayList<String> liveProviderStreamIds=new ArrayList<>();
    public static String returnSection="Live TV";
    public static String activeBrowseSection="Live TV";
    public static String epgServer="",epgUsername="",epgPassword="";
    private final int BG=Color.rgb(5,10,22), PANEL=0xEE10243D, MINT=Color.rgb(20,205,255);
    private final ExecutorService io=Executors.newFixedThreadPool(4);
    private final ArrayList<Playlist> playlists=new ArrayList<>();
    private LinearLayout root, savedBox;
    private ScrollView playlistManagerView;
    private EditText name, server, username, password, preferredXmltv, preferredXmltvServer, preferredXmltvUser, preferredXmltvPass;
    private Spinner type, m3uOutput;
    private Button savePlaylistButton, saveGuideButton;
    private TextView preferredGuideStatus;
    private int editingPlaylistIndex=-1;
    private SharedPreferences prefs;
    private Playlist currentPlaylist;
    private ArrayList<Stream> currentStreams;
    private boolean reopenStreamsAfterPlayer=false;
    private boolean browsingScreen=false;
    private boolean browsingSeriesDetail=false;
    private Stream currentSeriesDetail=null;
    private boolean returnFromTrailer=false;
    private static final String PREF_RETURN_TO_MOVIES_AFTER_TRAILER="return_to_movies_after_trailer";
    private static final String PREF_RETURN_PLAYLIST_NAME="return_to_movies_playlist_name";
    private boolean autoResumeLastChannel=false;
    private volatile String lastM3uXmltvUrl="";

    static class Playlist {
        String name,type,server,user,pass;
        Playlist(String n,String t,String s,String u,String p){name=n;type=t;server=s;user=u;pass=p;}
        JSONObject json() throws Exception { JSONObject o=new JSONObject();o.put("name",name);o.put("type",type);o.put("server",server);o.put("user",user);o.put("pass",pass);return o; }
    }
    static class Stream { String name,url,group,kind,seriesId,server,streamBase,user,pass,artwork,epgId,epgName,providerStreamId,description; boolean descriptionLoaded,descriptionLoading; ArrayList<Stream> episodes; Stream(String n,String u){this(n,u,"Uncategorized","Live TV");} Stream(String n,String u,String g){this(n,u,g,"Live TV");} Stream(String n,String u,String g,String k){name=n;url=u;group=(g==null||g.isEmpty())?"Uncategorized":g;kind=k;} }

    @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);prefs=getSharedPreferences("geesat_playlists",MODE_PRIVATE);if(sharedPlayer==null)sharedPlayer=new ExoPlayer.Builder(getApplicationContext()).build();buildUi();restore();if(!prefs.contains("device_mode")){int detected=android.content.res.Configuration.UI_MODE_TYPE_TELEVISION==((getResources().getConfiguration().uiMode)&android.content.res.Configuration.UI_MODE_TYPE_MASK)?1:0;prefs.edit().putInt("device_mode",detected).apply();showDeviceOption(true);}boolean returningFromPlayer=prefs.getBoolean("return_from_player",false);if(returningFromPlayer)prefs.edit().remove("return_from_player").apply();boolean trailerReturn=prefs.getBoolean(PREF_RETURN_TO_MOVIES_AFTER_TRAILER,false);String requested=getIntent().getStringExtra("open_playlist_name");boolean forceManager=getIntent().getBooleanExtra("open_playlist_manager",false)&&!trailerReturn&&!returningFromPlayer;String last=trailerReturn?prefs.getString(PREF_RETURN_PLAYLIST_NAME,prefs.getString("last_playlist_name","")):(forceManager?"":(requested==null||requested.isEmpty()?prefs.getString("last_playlist_name",""):requested));if(trailerReturn){activeBrowseSection="Movies";returnFromTrailer=true;}else if(returningFromPlayer){activeBrowseSection=prefs.getString("last_browse_section","Live TV");}if(!last.isEmpty()){for(Playlist p:playlists)if(p.name.equals(last)){autoResumeLastChannel=(requested==null||requested.isEmpty())&&!returningFromPlayer;loadPlaylist(p);break;}}}
    private void showDeviceOption(boolean firstRun){
        String[] modes={"Mobile","TV"};
        int detected=android.content.res.Configuration.UI_MODE_TYPE_TELEVISION==((getResources().getConfiguration().uiMode)&android.content.res.Configuration.UI_MODE_TYPE_MASK)?1:0;
        int saved=prefs.getInt("device_mode",detected);final int[] choice={saved};
        showTranslucentDialog(new AlertDialog.Builder(this).setTitle("Device Option").setMessage("Choose the layout that best matches your device. You can change this later.").setSingleChoiceItems(modes,saved,(d,w)->choice[0]=w).setPositiveButton("SAVE",(d,w)->{prefs.edit().putInt("device_mode",choice[0]).apply();applyDeviceMode();toast(choice[0]==1?"TV mode saved":"Mobile mode saved");}).setNegativeButton(firstRun?"Use detected device":"Cancel",(d,w)->{if(firstRun){prefs.edit().putInt("device_mode",detected).apply();applyDeviceMode();}}).setCancelable(!firstRun).create());
    }
    private void applyDeviceMode(){getWindow().getDecorView().setFocusableInTouchMode(true);getWindow().getDecorView().requestFocus();}

    private TextView text(String s,int size,int color){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);return v;}
    private EditText field(String hint,boolean secret){
        EditText e=new EditText(this);e.setSingleLine(true);e.setTextColor(Color.WHITE);e.setHintTextColor(0xff9ba9ba);e.setHint(hint);e.setTextSize(15);e.setPadding(16,7,16,7);
        e.setFocusable(true);e.setFocusableInTouchMode(true);e.setSelectAllOnFocus(false);e.setShowSoftInputOnFocus(prefs==null||prefs.getInt("device_mode",0)!=1);
        if(secret)e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setBackground(focusBackground(false));
        e.setOnFocusChangeListener((v,focused)->e.setBackground(focusBackground(focused)));
        if(prefs!=null&&prefs.getInt("device_mode",0)==1){
            e.setOnClickListener(v->{e.setShowSoftInputOnFocus(true);InputMethodManager imm=(InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);if(imm!=null)imm.showSoftInput(e,InputMethodManager.SHOW_IMPLICIT);});
        }
        return e;
    }
    private GradientDrawable focusBackground(boolean focused){
        GradientDrawable d=new GradientDrawable();d.setColor(focused?0xff173e69:0xff10243d);d.setCornerRadius(6);
        d.setStroke(focused?3:1,focused?0xff18d9ff:0xff526477);return d;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        if(prefs!=null&&prefs.getInt("device_mode",0)==1&&event.getAction()==KeyEvent.ACTION_DOWN){
            int key=event.getKeyCode();
            View[] order={preferredXmltvServer,preferredXmltvUser,preferredXmltvPass,preferredXmltv,saveGuideButton,name,type,m3uOutput,server,username,password,savePlaylistButton};
            View focused=getCurrentFocus();
            int index=-1;
            for(int i=0;i<order.length;i++)if(order[i]==focused){index=i;break;}
            if(index>=0&&(key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_UP)){
                int next=index+(key==KeyEvent.KEYCODE_DPAD_DOWN?1:-1);
                if(next>=0&&next<order.length){order[next].requestFocus();return true;}
            }
            if(index>=0&&(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER)){
                if(focused instanceof EditText){
                    EditText edit=(EditText)focused;
                    edit.requestFocus();
                    edit.setShowSoftInputOnFocus(true);
                    InputMethodManager imm=(InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
                    if(imm!=null)imm.showSoftInput(edit,InputMethodManager.SHOW_IMPLICIT);
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void enableTvFocus(){
        if(prefs.getInt("device_mode",0)!=1)return;
        playlistManagerView.setFocusable(false);playlistManagerView.setFocusableInTouchMode(false);
        playlistManagerView.setSmoothScrollingEnabled(true);
        root.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        root.setOnFocusChangeListener((v,focused)->{if(focused)playlistManagerView.smoothScrollTo(0,0);});
        playlistManagerView.getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus,newFocus)->{if(newFocus!=null&&newFocus.getParent()!=null){newFocus.post(()->{android.graphics.Rect r=new android.graphics.Rect();newFocus.getDrawingRect(r);try{playlistManagerView.offsetDescendantRectToMyCoords(newFocus,r);int top=Math.max(0,r.top-28),bottom=r.bottom+28;if(top<playlistManagerView.getScrollY())playlistManagerView.smoothScrollTo(0,top);else if(bottom>playlistManagerView.getScrollY()+playlistManagerView.getHeight())playlistManagerView.smoothScrollTo(0,bottom-playlistManagerView.getHeight());}catch(Exception ignored){}});}});
        View[] order={preferredXmltvServer,preferredXmltvUser,preferredXmltvPass,preferredXmltv,saveGuideButton,name,type,m3uOutput,server,username,password,savePlaylistButton};
        for(View v:order){v.setFocusable(true);v.setFocusableInTouchMode(true);v.setId(View.generateViewId());}
        for(int i=0;i<order.length;i++){
            if(i>0){order[i].setNextFocusUpId(order[i-1].getId());order[i].setNextFocusLeftId(order[i-1].getId());}
            if(i<order.length-1){order[i].setNextFocusDownId(order[i+1].getId());order[i].setNextFocusRightId(order[i+1].getId());}
        }
        name.post(()->{if(name!=null)name.requestFocus();});
    }
    private void attachPlaylistFocusScroll(View view){
        view.setOnFocusChangeListener((v,focused)->{
            if(focused&&playlistManagerView!=null){
                android.graphics.Rect rect=new android.graphics.Rect();
                v.getDrawingRect(rect);
                playlistManagerView.offsetDescendantRectToMyCoords(v,rect);
                int top=Math.max(0,rect.top-36),bottom=rect.bottom+36;
                int visibleTop=playlistManagerView.getScrollY(),visibleBottom=visibleTop+playlistManagerView.getHeight();
                if(top<visibleTop)playlistManagerView.smoothScrollTo(0,top);
                else if(bottom>visibleBottom)playlistManagerView.smoothScrollTo(0,bottom-playlistManagerView.getHeight());
            }
        });
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)attachPlaylistFocusScroll(group.getChildAt(i));}
    }
    private void buildUi(){
        playlistManagerView=new ScrollView(this);root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(22,20,22,30);root.setBackgroundColor(BG);playlistManagerView.addView(root);setContentView(playlistManagerView);
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.geesat_logo);logo.setScaleType(ImageView.ScaleType.FIT_CENTER);logo.setAdjustViewBounds(true);LinearLayout.LayoutParams logoParams=new LinearLayout.LayoutParams(-1,104);logoParams.bottomMargin=2;root.addView(logo,logoParams);
        TextView sub=text("PLAYLIST MANAGER",12,0xff9ba9ba);sub.setGravity(Gravity.CENTER);root.addView(sub);
        Button device=button("DEVICE OPTION: "+(prefs.getInt("device_mode",0)==1?"TV":"MOBILE")+"  •  CHANGE");device.setTextSize(12);LinearLayout.LayoutParams dp=match(44);dp.topMargin=10;root.addView(device,dp);device.setOnClickListener(v->showDeviceOption(false));
        space(14);TextView guideHeading=text("Preferred XMLTV Guide",19,Color.WHITE);guideHeading.setTypeface(null,1);root.addView(guideHeading);
        TextView guideNote=text("Use one XMLTV guide across your playlists. Gee Sat tries this guide first and falls back to each playlist’s own guide if it cannot load.",12,0xff9ba9ba);guideNote.setPadding(0,4,0,4);root.addView(guideNote);
        preferredXmltvServer=field("XMLTV server address (example: http://server:8080)",false);addField(preferredXmltvServer);
        preferredXmltvUser=field("XMLTV username",false);addField(preferredXmltvUser);
        preferredXmltvPass=field("XMLTV password",true);addField(preferredXmltvPass);
        TextView xmltvFormat=text("Gee Sat will build /xmltv.php?username=...&password=... automatically. You can also paste a complete XMLTV URL below.",11,0xff9ba9ba);root.addView(xmltvFormat);
        preferredGuideStatus=text(prefs.getString("last_epg_status",prefs.getString("preferred_xmltv_url","").isEmpty()?"":"Guide Saved — waiting for playlist test"),13,MINT);preferredGuideStatus.setTypeface(null,1);preferredGuideStatus.setPadding(4,8,4,8);preferredGuideStatus.setMaxLines(6);root.addView(preferredGuideStatus);
        preferredXmltv=field("Or paste complete XMLTV URL",false);addField(preferredXmltv);
        saveGuideButton=button(prefs.getInt("device_mode",0)==1?"ADD XMLTV\nSave this source as your preferred TV guide":"SAVE PREFERRED GUIDE");saveGuideButton.setTextSize(prefs.getInt("device_mode",0)==1?15:14);if(prefs.getInt("device_mode",0)==1){saveGuideButton.setMinHeight(66);styleTvAction(saveGuideButton);}saveGuideButton.setOnClickListener(v->savePreferredXmltv());root.addView(saveGuideButton,match(prefs.getInt("device_mode",0)==1?66:48));
        space(18);TextView h=text("Add Playlist",22,Color.WHITE);h.setTypeface(null,1);root.addView(h);
        name=field("Playlist name",false);addField(name);
        type=new Spinner(this);String[] choices={"Xtream Codes","M3U URL"};type.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,choices));type.setFocusable(true);type.setFocusableInTouchMode(true);type.setBackground(focusBackground(false));type.setOnFocusChangeListener((v,f)->type.setBackground(focusBackground(f)));root.addView(type,new LinearLayout.LayoutParams(-1,52));
        m3uOutput=new Spinner(this);m3uOutput.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"MPEG-TS (.ts)","HLS (.m3u8)","HLS (.hls)"}));m3uOutput.setSelection(0);root.addView(m3uOutput,new LinearLayout.LayoutParams(-1,48));
        server=field("Server URL or M3U playlist URL",false);addField(server);
        username=field("Username",false);addField(username);
        password=field("Password",true);addField(password);
        type.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(android.widget.AdapterView<?> parent){}
            public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
                boolean m3u=position==1;
                m3uOutput.setVisibility(m3u?View.VISIBLE:View.GONE);
                server.setHint(m3u?"Server address (example: http://server:8080)":"Xtream server URL");
                username.setHint(m3u?"M3U username":"Username (Xtream)");
                password.setHint(m3u?"M3U password":"Password (Xtream)");
                username.setVisibility(View.VISIBLE);password.setVisibility(View.VISIBLE);
            }
        });
         savePlaylistButton=button(prefs.getInt("device_mode",0)==1?"ADD PLAYLIST\nSave this IPTV server or M3U playlist":"ADD PLAYLIST");savePlaylistButton.setTextSize(prefs.getInt("device_mode",0)==1?15:14);if(prefs.getInt("device_mode",0)==1){savePlaylistButton.setMinHeight(66);styleTvAction(savePlaylistButton);}savePlaylistButton.setOnClickListener(v->savePlaylist());root.addView(savePlaylistButton,match(prefs.getInt("device_mode",0)==1?66:52));space(22);
        TextView sh=text("Your Playlists",21,Color.WHITE);sh.setTypeface(null,1);root.addView(sh);space(8);
        savedBox=new LinearLayout(this);savedBox.setOrientation(LinearLayout.VERTICAL);root.addView(savedBox);
        Button cancelEdit=button("CANCEL EDIT");cancelEdit.setTextSize(12);cancelEdit.setTextColor(Color.WHITE);cancelEdit.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff40516a));cancelEdit.setOnClickListener(v->cancelPlaylistEdit());root.addView(cancelEdit,match(44));
        TextView note=text("Add an Xtream Codes server or an M3U playlist URL. Saved playlists remain on this device.",12,0xff9ba9ba);note.setPadding(0,20,0,0);root.addView(note);
        ImageView theater=new ImageView(this);theater.setImageResource(R.drawable.playlist_theater);theater.setScaleType(ImageView.ScaleType.CENTER_CROP);theater.setContentDescription("Gee Sat home theater background");LinearLayout.LayoutParams theaterParams=new LinearLayout.LayoutParams(-1,260);theaterParams.topMargin=18;root.addView(theater,theaterParams);
        enableTvFocus();
    }
    private void addField(EditText e){LinearLayout.LayoutParams lp=match(52);lp.topMargin=7;root.addView(e,lp);}
    private LinearLayout.LayoutParams match(int h){return new LinearLayout.LayoutParams(-1,h);}
    private void space(int h){View v=new View(this);root.addView(v,match(h));}
    private Button button(String s){Button b=new Button(this);b.setText(s);b.setTextColor(BG);b.setTextSize(14);b.setTypeface(null,1);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(MINT));return b;}
    private String withHttpScheme(String value){
        String v=value==null?"":value.trim();
        if(v.isEmpty()||v.startsWith("http://")||v.startsWith("https://"))return v;
        if(v.startsWith("//"))return "http:"+v;
        return "http://"+v;
    }
    private void savePreferredXmltv(){
        String address=preferredXmltv.getText().toString().trim();
        String base=withHttpScheme(preferredXmltvServer.getText().toString());
        String userValue=preferredXmltvUser.getText().toString().trim();
        String passValue=preferredXmltvPass.getText().toString();
        if(!base.isEmpty()||!userValue.isEmpty()||!passValue.isEmpty()){
            if(!(base.startsWith("http://")||base.startsWith("https://"))){toast("Enter an XMLTV server address beginning with http:// or https://.");return;}
            if(userValue.isEmpty()||passValue.isEmpty()){toast("Enter the XMLTV username and password.");return;}
            base=base.replaceAll("/+$","");
            if(base.toLowerCase(Locale.ROOT).endsWith("/xmltv.php"))base=base.substring(0,base.length()-9).replaceAll("/+$","");
            try{address=base+"/xmltv.php?username="+enc(userValue)+"&password="+enc(passValue);}catch(Exception e){toast("Could not build the XMLTV URL.");return;}
        }
        if(!address.isEmpty())address=withHttpScheme(address);
        prefs.edit().putString("preferred_xmltv_url",address).apply();
        preferredXmltvServer.setText("");preferredXmltvUser.setText("");preferredXmltvPass.setText("");preferredXmltv.setText("");
        String savedStatus=address.isEmpty()?"Preferred XMLTV guide cleared. Save a guide or load a playlist to test EPG.":"Preferred XMLTV guide saved. Load a playlist to test it; result will appear here.";
        prefs.edit().putString("last_epg_status",savedStatus).apply();
        preferredGuideStatus.setText(savedStatus);
        toast(address.isEmpty()?"Preferred XMLTV guide cleared.":"Guide Saved");
    }
    private void savePlaylist(){
        String n=name.getText().toString().trim(),t=type.getSelectedItem().toString(),s=withHttpScheme(server.getText().toString()),u=username.getText().toString().trim(),p=password.getText().toString();
        if(n.isEmpty())n="Playlist "+(playlists.size()+1);
        if(!(s.startsWith("http://")||s.startsWith("https://"))){toast("Enter a server address beginning with http:// or https://");return;}
        if(u.isEmpty()||p.isEmpty()){toast("Enter the username and password.");return;}
        if(t.startsWith("M3U")){
            try{s=buildM3uPlusUrl(s,u,p,m3uOutput.getSelectedItemPosition()==2?"hls":(m3uOutput.getSelectedItemPosition()==1?"m3u8":"ts"));}catch(Exception e){toast("Could not build M3U URL: "+e.getMessage());return;}
        }
        Playlist updated=new Playlist(n,t,s,u,p);
        if(editingPlaylistIndex>=0&&editingPlaylistIndex<playlists.size()){
            playlists.set(editingPlaylistIndex,updated);
            editingPlaylistIndex=-1;
            savePlaylistButton.setText("ADD PLAYLIST");
            persist();renderSaved();clearPlaylistEditor();
            toast("Playlist changes saved.");
        }else{
            playlists.add(updated);persist();renderSaved();clearPlaylistEditor();toast("Playlist added.");
        }
    }
    private String buildM3uPlusUrl(String serverAddress,String userValue,String passValue,String output)throws Exception{
        String entered=serverAddress.trim();
        // If the user pasted the complete working M3U Plus URL, preserve it exactly.
        // Rebuilding it would append a second /get.php query and break the playlist request.
        String lower=entered.toLowerCase(Locale.ROOT);
        if(lower.contains("/get.php?")||lower.endsWith("/get.php"))return entered;
        String base=entered.replaceAll("/+$","");
        return base+"/get.php?username="+enc(userValue)+"&password="+enc(passValue)+"&type=m3u_plus&output="+enc(output);
    }
    private void clearPlaylistEditor(){name.setText("");server.setText("");username.setText("");password.setText("");type.setSelection(0);}
    private void beginEditPlaylist(int index){
        if(index<0||index>=playlists.size())return;
        Playlist selected=playlists.get(index);editingPlaylistIndex=index;
        name.setText(selected.name);username.setText(selected.user);password.setText(selected.pass);
        boolean m3u=selected.type.startsWith("M3U");
        if(m3u){
            try{
                android.net.Uri uri=android.net.Uri.parse(selected.server);
                server.setText(uri.getScheme()+"://"+uri.getAuthority());
                if(selected.user.isEmpty())username.setText(uri.getQueryParameter("username"));
                if(selected.pass.isEmpty())password.setText(uri.getQueryParameter("password"));
            }catch(Exception ignored){server.setText(selected.server);}
        }else server.setText(selected.server);
        type.setSelection(m3u?1:0);
        if(m3u){String output=android.net.Uri.parse(selected.server).getQueryParameter("output");m3uOutput.setSelection("hls".equalsIgnoreCase(output)?2:("m3u8".equalsIgnoreCase(output)?1:0));}
        savePlaylistButton.setText("SAVE CHANGES");
        playlistManagerView.post(()->playlistManagerView.smoothScrollTo(0,0));
        name.requestFocus();
        toast("Edit the details above, then select SAVE CHANGES. Use Cancel Edit to leave unchanged.");
    }
    private void cancelPlaylistEdit(){editingPlaylistIndex=-1;savePlaylistButton.setText("ADD PLAYLIST");clearPlaylistEditor();toast("Playlist edit cancelled.");}
    private void restore(){try{JSONArray a=new JSONArray(prefs.getString("items","[]"));for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);playlists.add(new Playlist(o.optString("name"),o.optString("type"),o.optString("server"),o.optString("user"),o.optString("pass")));}}catch(Exception ignored){}renderSaved();}
    private void persist(){try{JSONArray a=new JSONArray();for(Playlist p:playlists)a.put(p.json());prefs.edit().putString("items",a.toString()).apply();}catch(Exception ignored){}}
    private void renderSaved(){
        savedBox.removeAllViews();
        if(playlists.isEmpty()){TextView empty=text("No playlists added yet.",14,0xff9ba9ba);savedBox.addView(empty);return;}
        for(int i=0;i<playlists.size();i++){
            final int index=i; Playlist p=playlists.get(i);
            LinearLayout card=new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(12,8,12,8); card.setBackgroundColor(0xE6122C4A);
            LinearLayout.LayoutParams cp=match(-2); cp.topMargin=8; savedBox.addView(card,cp);
            TextView label=text(p.name+"\n"+(p.type.startsWith("Xtream")?"Xtream Codes":"M3U playlist"),15,Color.WHITE); label.setTypeface(null,1); card.addView(label,match(-2));
            boolean tv=prefs.getInt("device_mode",0)==1;LinearLayout actions=new LinearLayout(this);actions.setOrientation(tv?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);actions.setGravity(Gravity.CENTER_VERTICAL);card.addView(actions,match(tv?-2:48));
            Button open=button(tv?"LOAD PLAYLIST\nOpen and play this saved playlist":"OPEN");open.setTextSize(tv?14:12);LinearLayout.LayoutParams op=tv?match(58):new LinearLayout.LayoutParams(0,44,1);if(!tv)op.rightMargin=5;actions.addView(open,op);styleTvAction(open);open.setOnClickListener(v->loadPlaylist(playlists.get(index)));
            Button edit=button(tv?"EDIT PLAYLIST\nChange server or playlist details":"EDIT");edit.setTextSize(tv?14:12);edit.setTextColor(Color.WHITE);edit.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff40516a));LinearLayout.LayoutParams ep=tv?match(58):new LinearLayout.LayoutParams(0,44,1);if(!tv)ep.rightMargin=5;actions.addView(edit,ep);styleTvAction(edit);edit.setOnClickListener(v->beginEditPlaylist(index));
            Button del=button(tv?"REMOVE PLAYLIST\nDelete this saved playlist":"REMOVE");del.setTextSize(tv?14:12);del.setTextColor(Color.WHITE);del.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff713b48));actions.addView(del,tv?match(58):new LinearLayout.LayoutParams(0,44,1));styleTvAction(del);del.setOnClickListener(v->showTranslucentDialog(new AlertDialog.Builder(this).setMessage("Remove "+p.name+"?").setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->{playlists.remove(index);if(editingPlaylistIndex==index)cancelPlaylistEdit();else if(editingPlaylistIndex>index)editingPlaylistIndex--;persist();renderSaved();}).create()));
        }
    }
    private void styleTvAction(Button b){
        b.setFocusable(true);b.setFocusableInTouchMode(true);
        b.setOnFocusChangeListener((v,focused)->{
            b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(focused?0xff00cfe8:0xff1765a8));
            b.setTextColor(focused?0xff06172a:Color.WHITE);
            b.setScaleX(focused?1.02f:1f);b.setScaleY(focused?1.02f:1f);
        });
    }
    private void loadPlaylist(Playlist p){
        prefs.edit().putString("last_playlist_name",p.name).apply();
        toast("Loading "+p.name+"…");
        io.execute(()->{try{ArrayList<Stream> streams=p.type.startsWith("Xtream")?loadXtream(p):loadM3u(p);runOnUiThread(()->{if(prefs.getBoolean(PREF_RETURN_TO_MOVIES_AFTER_TRAILER,false)){activeBrowseSection="Movies";returnFromTrailer=false;prefs.edit().putBoolean(PREF_RETURN_TO_MOVIES_AFTER_TRAILER,false).remove(PREF_RETURN_PLAYLIST_NAME).putString("last_browse_section","Movies").apply();}showStreams(p,streams);});io.execute(()->loadPlaylistEpgInBackground(p,streams));}catch(Exception e){runOnUiThread(()->toast("Could not load playlist: "+e.getMessage()));}});
    }
    private ArrayList<Stream> loadXtream(Playlist p)throws Exception{
        lastXtreamLoadError="";currentUser=p.user;currentPass=p.pass;String base=p.server.replaceAll("/+$","");epgServer=base;epgUsername=p.user;epgPassword=p.pass;String auth="username="+enc(p.user)+"&password="+enc(p.pass);String streamBase=resolveXtreamStreamBase(base,auth);ArrayList<Stream> out=new ArrayList<>();
        loadXtreamSection(out,base,streamBase,auth,"get_live_categories","get_live_streams","Live TV","live");
        loadXtreamSection(out,base,streamBase,auth,"get_vod_categories","get_vod_streams","Movies","movie");
        loadXtreamSection(out,base,streamBase,auth,"get_series_categories","get_series","Series","series");
        return out;
    }
    private String resolveXtreamStreamBase(String base,String auth){
        try{
            JSONObject response=new JSONObject(get(base+"/player_api.php?"+auth));
            JSONObject server=response.optJSONObject("server_info");
            if(server==null)return base;
            String host=server.optString("url","").trim();
            if(host.isEmpty())return base;
            String protocol=server.optString("server_protocol","").trim();
            if(protocol.isEmpty())protocol=android.net.Uri.parse(base).getScheme();
            if(protocol==null||protocol.isEmpty())protocol="http";
            protocol=protocol.replace("://","").toLowerCase(Locale.ROOT);
            String port=server.optString(protocol.equals("https")?"https_port":"port","").trim();
            String origin=host.contains("://")?host:protocol+"://"+host;
            android.net.Uri uri=android.net.Uri.parse(origin);
            if(uri.getPort()<0&&!port.isEmpty()&&!port.equals("0"))origin=origin+":"+port;
            return origin.replaceAll("/+$","");
        }catch(Exception ignored){return base;}
    }
    private String lastXtreamLoadError="";
    private void loadXtreamSection(ArrayList<Stream> out,String base,String streamBase,String auth,String catAction,String listAction,String kind,String path)throws Exception{
        java.util.HashMap<String,String> names=new java.util.HashMap<>();
        // Category metadata is optional; some providers return an empty or unsupported category action.
        try{
            JSONArray cats=new JSONArray(get(base+"/player_api.php?"+auth+"&action="+catAction));
            for(int i=0;i<cats.length();i++){JSONObject o=cats.getJSONObject(i);names.put(o.optString("category_id"),o.optString("category_name","Uncategorized"));}
        }catch(Exception ignored){}
        // Fetch the actual stream list independently so a category error cannot hide working content.
        try{
            JSONArray a=new JSONArray(get(base+"/player_api.php?"+auth+"&action="+listAction));
            for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);String id=o.optString(path.equals("series")?"series_id":"stream_id");if(id.isEmpty())continue;String art=o.optString(path.equals("series")?"cover":"stream_icon");String ext=o.optString("container_extension",path.equals("live")?"ts":"mp4");if(ext.isEmpty())ext=path.equals("live")?"ts":"mp4";String url=streamBase+"/"+path+"/"+android.net.Uri.encode(pUser())+"/"+android.net.Uri.encode(pPass())+"/"+android.net.Uri.encode(id)+"."+ext;String cat=names.get(o.optString("category_id"));Stream item=new Stream(o.optString("name",kind+" "+(i+1)),url,cat,kind);item.artwork=art;item.epgId=o.optString("epg_channel_id");item.providerStreamId=id;item.server=base;item.streamBase=streamBase;item.user=currentUser;item.pass=currentPass;if(kind.equals("Series"))item.seriesId=id;out.add(item);}
        }catch(Exception e){
            android.net.Uri apiUri=android.net.Uri.parse(base+"/player_api.php");
            String safeApi=apiUri.getScheme()+"://"+apiUri.getHost()+(apiUri.getPort()<0?"":":"+apiUri.getPort())+apiUri.getPath();
            String sectionError=kind+": "+e.getMessage()+" ["+safeApi+"?action="+listAction+"]";
            lastXtreamLoadError=lastXtreamLoadError.isEmpty()?sectionError:lastXtreamLoadError+" | "+sectionError;
        }
    }
    private String currentUser,currentPass;
    private String pUser(){return currentUser==null?"":currentUser;}
    private String pPass(){return currentPass==null?"":currentPass;}
    private HttpURLConnection openPlaylistConnection(String address)throws Exception{
        URL current=new URL(address);
        for(int redirects=0;redirects<=8;redirects++){
            String protocol=current.getProtocol();
            if(!"http".equalsIgnoreCase(protocol)&&!"https".equalsIgnoreCase(protocol))throw new Exception("Playlist redirect used an unsupported protocol.");
            HttpURLConnection connection=(HttpURLConnection)current.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(20000);connection.setReadTimeout(60000);
            connection.setRequestProperty("User-Agent","GeeSat/1.0");
            connection.setRequestProperty("Accept","application/vnd.apple.mpegurl,application/x-mpegURL,audio/x-mpegurl,*/*");
            int code=connection.getResponseCode();
            if(code==301||code==302||code==303||code==307||code==308){
                String location=connection.getHeaderField("Location");
                connection.disconnect();
                if(location==null||location.trim().isEmpty())throw new Exception("HTTP "+code+" redirect did not include a destination.");
                current=new URL(current,location.trim());
                continue;
            }
            if(code<200||code>=300){connection.disconnect();throw new Exception("HTTP "+code);}
            return connection;
        }
        throw new Exception("Playlist URL redirected too many times.");
    }
    private String deriveM3uXmltvUrl(Playlist p){
        try{
            android.net.Uri uri=android.net.Uri.parse(p.server);
            String scheme=uri.getScheme()==null?"http":uri.getScheme();
            String authority=uri.getAuthority();
            if(authority==null||authority.isEmpty())return "";
            String serverPath=uri.getPath()==null?"":uri.getPath().replaceAll("/+$","");
            String lowerPath=serverPath.toLowerCase(Locale.ROOT);
            String user=p.user==null?"":p.user,pass=p.pass==null?"":p.pass;
            if(user.isEmpty())user=uri.getQueryParameter("username");
            if(pass.isEmpty())pass=uri.getQueryParameter("password");
            String path;
            if(lowerPath.endsWith("/get.php"))path=serverPath.substring(0,serverPath.length()-8)+"/xmltv.php";
            else if(lowerPath.endsWith("/xmltv.php"))path=serverPath;
            else if((user==null||user.isEmpty()||pass==null||pass.isEmpty())&&!serverPath.isEmpty()){
                // Xtream M3U URLs commonly embed credentials as /username/password/output-id.
                // Extract them and request XMLTV from the server root, not from that URL path.
                String[] parts=serverPath.split("/");
                if(parts.length>=4&&!parts[1].isEmpty()&&!parts[2].isEmpty()){
                    if(user==null||user.isEmpty())user=android.net.Uri.decode(parts[1]);
                    if(pass==null||pass.isEmpty())pass=android.net.Uri.decode(parts[2]);
                    path="/xmltv.php";
                }else path=serverPath+"/xmltv.php";
            }else if(serverPath.isEmpty())path="/xmltv.php";
            else path=serverPath+"/xmltv.php";
            if(!path.startsWith("/"))path="/"+path;
            if(user==null||user.isEmpty()||pass==null||pass.isEmpty())return "";
            return scheme+"://"+authority+path+"?username="+enc(user)+"&password="+enc(pass);
        }catch(Exception e){return "";}
    }
    private ArrayList<Stream> loadM3u(Playlist p)throws Exception{
        ArrayList<Stream> out=new ArrayList<>();HttpURLConnection c=openPlaylistConnection(p.server);
        try{
            BufferedReader reader=new BufferedReader(new InputStreamReader(c.getInputStream()),32768);
            String line,title="Channel",group="Uncategorized",logo="",epgId="",epgName="",xmltvUrl="";
            final int maxNonLiveEntries=35000;
            int liveEntries=0,nonLiveEntries=0;
            while((line=reader.readLine())!=null){
                line=line.trim();
                if(line.startsWith("#EXTM3U")){java.util.regex.Matcher xm=java.util.regex.Pattern.compile("(?i)(?:x-tvg-url|url-tvg)\\s*=\\s*[\\\"\\\']([^\\\"\\\']+)[\\\"\\\']").matcher(line);if(xm.find())xmltvUrl=xm.group(1).trim();}else if(line.startsWith("#EXTINF")){
                    int comma=line.lastIndexOf(',');if(comma>=0)title=line.substring(comma+1).trim();
                    int gi=line.indexOf("group-title=\"");if(gi>=0){int gs=gi+13,ge=line.indexOf("\"",gs);if(ge>gs)group=line.substring(gs,ge);}int li=line.indexOf("tvg-logo=\"");if(li>=0){int ls=li+10,le=line.indexOf("\"",ls);if(le>ls)logo=line.substring(ls,le);}int ei=line.indexOf("tvg-id=\"");if(ei>=0){int es=ei+8,ee=line.indexOf("\"",es);if(ee>es)epgId=line.substring(es,ee);}int ni=line.indexOf("tvg-name=\"");if(ni>=0){int ns=ni+10,ne=line.indexOf("\"",ns);if(ne>ns)epgName=line.substring(ns,ne);}
                }else if(!line.isEmpty()&&!line.startsWith("#")){String lower=(group+" "+title+" "+line).toLowerCase(java.util.Locale.ROOT);String streamUrl=line.toLowerCase(java.util.Locale.ROOT);String kind;if(streamUrl.matches(".*://[^/]+/(?:live|stream)/.*"))kind="Live TV";else if(streamUrl.matches(".*://[^/]+/series/.*"))kind="Series";else if(streamUrl.matches(".*://[^/]+/(?:movie|vod)/.*"))kind="Movies";else kind=(lower.contains("series")||lower.contains("/series/")||lower.contains("tv show"))?"Series":((lower.contains("movie")||lower.contains("vod")||lower.contains("/movie/")||lower.contains("film"))?"Movies":"Live TV");boolean keep="Live TV".equals(kind)?liveEntries<100000:nonLiveEntries<maxNonLiveEntries;if(keep){Stream item=new Stream(title,line,group,kind);item.artwork=logo;item.epgId=epgId;item.epgName=epgName;out.add(item);if("Live TV".equals(kind))liveEntries++;else nonLiveEntries++;}title="Channel";logo="";epgId="";epgName="";}
            }
            reader.close();
            // Try every guide supplied by the playlist first, then its provider XMLTV
            // endpoint, and use the separately saved Preferred XMLTV only as a fallback.
            lastM3uXmltvUrl=xmltvUrl;
            return out;
        }finally{c.disconnect();}
    }
    private void loadPlaylistEpgInBackground(Playlist p,ArrayList<Stream> streams){
        java.util.ArrayList<String> playlistSources=new java.util.ArrayList<>();
        if(p.type.startsWith("Xtream")){
            String base=p.server.replaceAll("/+$","");
            try{playlistSources.add(base+"/xmltv.php?username="+enc(p.user)+"&password="+enc(p.pass));}catch(Exception ignored){}
        }else{
            String declared=lastM3uXmltvUrl;
            if(declared!=null&&!declared.trim().isEmpty())for(String source:declared.split("[,|]")){String candidate=source.trim();if(!candidate.isEmpty())playlistSources.add(candidate);}
            String provider=deriveM3uXmltvUrl(p);
            if(!provider.isEmpty()&&!playlistSources.contains(provider))playlistSources.add(provider);
        }
        String preferred=prefs.getString("preferred_xmltv_url","").trim();
        String loaded=loadPlaylistEpgSources(streams,playlistSources,preferred);
        String status=lastEpgLoadDiagnostic;
        prefs.edit().putString("last_epg_status",status).apply();
        runOnUiThread(()->{
            if(preferredGuideStatus!=null)preferredGuideStatus.setText(status);
            if(currentPlaylist==p&&browseRefresh!=null)browseRefresh.run();
            if(currentPlaylist==p&&browseEpgSummary!=null)updateBrowseEpgSummary();
            if(currentPlaylist==p&&!status.startsWith("Playlist/provider XMLTV loaded")&&!status.startsWith("Preferred XMLTV loaded"))toast(status.length()>180?status.substring(0,180):status);
        });
    }
    private long xmltvTime(String value){
        try{String v=value.trim();SimpleDateFormat f;if(v.matches(".*[+-]\\d{4}$"))f=new SimpleDateFormat("yyyyMMddHHmmss Z",Locale.US);else{f=new SimpleDateFormat("yyyyMMddHHmmss",Locale.US);f.setTimeZone(TimeZone.getTimeZone("UTC"));}return f.parse(v).getTime();}catch(Exception e){return 0;}
    }
    private String normalizeEpgName(String value){if(value==null)return "";return value.toLowerCase(Locale.ROOT).replaceAll("\\[[^]]*\\]","").replaceAll("[^a-z0-9]+"," ").trim().replaceAll("\\s+"," ");}
    private volatile String lastEpgLoadDiagnostic="";
    private String safeXmltvSource(String address){
        try{android.net.Uri u=android.net.Uri.parse(address);return u.getScheme()+"://"+u.getHost()+(u.getPort()<0?"":":"+u.getPort())+(u.getPath()==null?"":u.getPath());}
        catch(Exception e){return "XMLTV source";}
    }
    private String loadPlaylistEpgSources(ArrayList<Stream> streams,java.util.List<String> playlistSources,String preferred){
        java.util.HashMap<String,ArrayList<EpgProgram>> previous=new java.util.HashMap<>(epgByChannel);
        epgByChannel.clear();
        boolean playlistLoaded=false;StringBuilder errors=new StringBuilder();int attempted=0;
        for(String source:playlistSources){
            if(source==null||source.trim().isEmpty())continue;
            attempted++;
            try{
                loadXmltv(source.trim(),streams,playlistLoaded);
                if(hasEpgForStreams(streams))playlistLoaded=true;
                else if(errors.length()<900)errors.append(safeXmltvSource(source)).append(": no matching programme records; ");
            }catch(Exception e){if(errors.length()<900)errors.append(safeXmltvSource(source)).append(": ").append(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()).append("; ");}
        }
        if(playlistLoaded){lastEpgLoadDiagnostic="Playlist/provider XMLTV loaded ("+epgByChannel.size()+" guide keys).";return "playlist";}
        if(preferred!=null&&!preferred.trim().isEmpty()){
            try{
                loadXmltv(preferred.trim(),streams,false);
                if(hasEpgForStreams(streams)){lastEpgLoadDiagnostic="Preferred XMLTV loaded ("+epgByChannel.size()+" guide keys).";return "preferred";}
                if(errors.length()<900)errors.append("Preferred XMLTV: no matching programme records; ");
            }catch(Exception e){if(errors.length()<900)errors.append("Preferred XMLTV ").append(safeXmltvSource(preferred)).append(": ").append(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()).append("; ");}
        }else if(attempted==0){errors.append("No playlist XMLTV URL was found and no Preferred XMLTV URL is saved.");}
        epgByChannel.clear();epgByChannel.putAll(previous);
        lastEpgLoadDiagnostic="EPG failed: "+errors.toString();
        return "";
    }
    private boolean hasEpgForStreams(ArrayList<Stream> streams){
        for(Stream st:streams)if("Live TV".equals(st.kind)){
            String[] keys={st.epgId,st.providerStreamId,"name:"+normalizeEpgName(st.name),"name:"+normalizeEpgName(st.epgName)};
            for(String key:keys)if(key!=null&&!key.trim().isEmpty()){
                ArrayList<EpgProgram> programs=epgByChannel.get(key.trim());
                if(programs!=null&&!programs.isEmpty())return true;
            }
        }
        return false;
    }
    private HttpURLConnection openXmltvConnection(String address)throws Exception{
        URL current=new URL(address);
        for(int redirects=0;redirects<=8;redirects++){
            String protocol=current.getProtocol();
            if(!"http".equalsIgnoreCase(protocol)&&!"https".equalsIgnoreCase(protocol))throw new Exception("XMLTV redirect used an unsupported protocol.");
            HttpURLConnection connection=(HttpURLConnection)current.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(20000);connection.setReadTimeout(60000);
            connection.setRequestProperty("User-Agent","GeeSat/1.0");
            connection.setRequestProperty("Accept","application/xml,text/xml,application/gzip,*/*");
            int code=connection.getResponseCode();
            if(code==301||code==302||code==303||code==307||code==308){
                String location=connection.getHeaderField("Location");
                connection.disconnect();
                if(location==null||location.trim().isEmpty())throw new Exception("XMLTV HTTP "+code+" redirect did not include a destination.");
                current=new URL(current,location.trim());
                continue;
            }
            if(code<200||code>=300){connection.disconnect();throw new Exception("XMLTV HTTP "+code);}
            return connection;
        }
        throw new Exception("XMLTV URL redirected too many times.");
    }
    private void loadXmltv(String address,ArrayList<Stream> streams)throws Exception{loadXmltv(address,streams,false);}
    private void loadXmltv(String address,ArrayList<Stream> streams,boolean fallback)throws Exception{
        java.util.HashMap<String,Stream> wanted=new java.util.HashMap<>();
        for(Stream st:streams)if("Live TV".equals(st.kind)){
            if(st.epgId!=null&&!st.epgId.trim().isEmpty())wanted.put(st.epgId.trim(),st);
            String normalized=normalizeEpgName(st.name);if(!normalized.isEmpty())wanted.put("name:"+normalized,st);
            String tvgName=normalizeEpgName(st.epgName);if(!tvgName.isEmpty())wanted.put("name:"+tvgName,st);
        }
        if(wanted.isEmpty())throw new Exception("No live channel identifiers found");
        HttpURLConnection connection=openXmltvConnection(address);
        java.util.HashMap<String,String> aliasToPlaylistId=new java.util.HashMap<>();
        java.util.HashMap<String,Stream> playlistNames=new java.util.HashMap<>();
        for(Stream st:streams)if("Live TV".equals(st.kind)){String a=normalizeEpgName(st.name),b=normalizeEpgName(st.epgName);if(!a.isEmpty())playlistNames.putIfAbsent(a,st);if(!b.isEmpty())playlistNames.putIfAbsent(b,st);}
        java.util.HashMap<String,ArrayList<EpgProgram>> parsed=new java.util.HashMap<>();
        try{
            int code=connection.getResponseCode();if(code<200||code>=300)throw new Exception("XMLTV HTTP "+code);
            InputStream raw=new BufferedInputStream(connection.getInputStream());
            raw.mark(4);int first=raw.read(),second=raw.read();raw.reset();
            boolean gzip="gzip".equalsIgnoreCase(connection.getContentEncoding())||(first==0x1f&&second==0x8b);
            InputStream xmlInput=gzip?new GZIPInputStream(raw):raw;
            XmlPullParser parser=XmlPullParserFactory.newInstance().newPullParser();parser.setInput(xmlInput,null);
            long now=System.currentTimeMillis(),minTime=now-12L*60*60*1000,maxTime=now+14L*24*60*60*1000;
            int event=parser.getEventType(),total=0;String channelId=null,programmeId=null,startTime=null,stopTime=null,title=null,desc=null,field=null;boolean inChannel=false;
            while(event!=XmlPullParser.END_DOCUMENT){
                if(event==XmlPullParser.START_TAG){
                    String tag=parser.getName();
                    if("channel".equals(tag)){channelId=parser.getAttributeValue(null,"id");inChannel=true;}
                    else if("programme".equals(tag)){programmeId=parser.getAttributeValue(null,"channel");startTime=parser.getAttributeValue(null,"start");stopTime=parser.getAttributeValue(null,"stop");title="";desc="";inChannel=false;}
                    else if(inChannel&&"display-name".equals(tag))field="display-name";
                    else if(!inChannel&&("title".equals(tag)||"desc".equals(tag)))field=tag;
                }else if(event==XmlPullParser.TEXT&&field!=null){
                    String value=parser.getText()==null?"":parser.getText().trim();
                    if("display-name".equals(field)&&channelId!=null&&!value.isEmpty()){
                        String normalized=normalizeEpgName(value);
                        Stream match=playlistNames.get(normalized);
                        if(match==null&&!normalized.isEmpty()){for(java.util.Map.Entry<String,Stream> candidate:playlistNames.entrySet()){String name=candidate.getKey();if(name.endsWith(" "+normalized)||normalized.endsWith(" "+name)){match=candidate.getValue();break;}}}
                        if(match!=null){
                            String playlistName=normalizeEpgName(match.name),playlistTvgName=normalizeEpgName(match.epgName);
                            String target=match.epgId==null||match.epgId.trim().isEmpty()?(!playlistTvgName.isEmpty()?"name:"+playlistTvgName:"name:"+playlistName):match.epgId.trim();
                            aliasToPlaylistId.put(channelId,target);
                            if(!playlistName.isEmpty())wanted.putIfAbsent("name:"+playlistName,match);
                            if(!playlistTvgName.isEmpty())wanted.putIfAbsent("name:"+playlistTvgName,match);
                        }
                    }else if("title".equals(field)&&title!=null&&title.length()<1000)title+=value;
                    else if("desc".equals(field)&&desc!=null&&desc.length()<3000)desc+=value;
                }else if(event==XmlPullParser.END_TAG){
                    String tag=parser.getName();if("display-name".equals(tag)||"title".equals(tag)||"desc".equals(tag))field=null;
                    else if("channel".equals(tag)){channelId=null;inChannel=false;}
                    else if("programme".equals(tag)){
                        long st=xmltvTime(startTime),en=xmltvTime(stopTime);
                        if(programmeId!=null&&!programmeId.trim().isEmpty()&&st>0&&en>st&&en>=minTime&&st<=maxTime
                                &&(wanted.containsKey(programmeId)||aliasToPlaylistId.containsKey(programmeId))){
                            EpgProgram program=new EpgProgram(st,en,title==null?"":title,desc==null?"":desc);
                            // Keep every programme for a channel used by this playlist. Do not
                            // impose a global XMLTV record cap: providers may list unrelated regions first.
                            ArrayList<EpgProgram> direct=parsed.get(programmeId);
                            if(direct==null){direct=new ArrayList<>();parsed.put(programmeId,direct);}
                            direct.add(program);
                            String alias=aliasToPlaylistId.get(programmeId);
                            if(alias!=null&&!alias.equals(programmeId)&&wanted.containsKey(alias)){
                                ArrayList<EpgProgram> mapped=parsed.get(alias);
                                if(mapped==null){mapped=new ArrayList<>();parsed.put(alias,mapped);}
                                mapped.add(program);
                            }
                            total++;
                        }
                        programmeId=null;startTime=null;stopTime=null;title=null;desc=null;field=null;
                    }
                }
                event=parser.next();
            }
            if(parsed.isEmpty())throw new Exception("XMLTV loaded but no channel IDs or names matched this playlist");
            for(ArrayList<EpgProgram> list:parsed.values())java.util.Collections.sort(list,(a,b)->Long.compare(a.start,b.start));
            for(java.util.Map.Entry<String,ArrayList<EpgProgram>> entry:parsed.entrySet()){
                if(!fallback||!MainActivity.epgByChannel.containsKey(entry.getKey()))MainActivity.epgByChannel.put(entry.getKey(),entry.getValue());
                Stream st=wanted.get(entry.getKey());
                if(st!=null){
                    if(st.epgId!=null&&!st.epgId.isEmpty()&&(!fallback||!MainActivity.epgByChannel.containsKey(st.epgId)))MainActivity.epgByChannel.put(st.epgId,entry.getValue());
                    if(st.providerStreamId!=null&&!st.providerStreamId.isEmpty()&&(!fallback||!MainActivity.epgByChannel.containsKey(st.providerStreamId)))MainActivity.epgByChannel.put(st.providerStreamId,entry.getValue());
                }
            }
        }finally{connection.disconnect();}
    }
    private String get(String address)throws Exception{
        URL current=new URL(address);
        for(int redirects=0;redirects<=8;redirects++){
            String protocol=current.getProtocol();
            if(!"http".equalsIgnoreCase(protocol)&&!"https".equalsIgnoreCase(protocol))throw new Exception("API redirect used an unsupported protocol.");
            HttpURLConnection c=(HttpURLConnection)current.openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(20000);c.setReadTimeout(60000);
            c.setRequestProperty("User-Agent","GeeSat/1.0");c.setRequestProperty("Accept","application/json,text/plain,*/*");
            int code=c.getResponseCode();
            if(code==301||code==302||code==303||code==307||code==308){
                String location=c.getHeaderField("Location");c.disconnect();
                if(location==null||location.trim().isEmpty())throw new Exception("HTTP "+code+" redirect did not include a destination.");
                current=new URL(current,location.trim());continue;
            }
            if(code<200||code>=300){c.disconnect();throw new Exception("HTTP "+code);}
            try{
                BufferedReader reader=new BufferedReader(new InputStreamReader(c.getInputStream()));
                StringBuilder b=new StringBuilder();String line;
                while((line=reader.readLine())!=null)b.append(line).append('\n');
                reader.close();return b.toString();
            }finally{c.disconnect();}
        }
        throw new Exception("API URL redirected too many times.");
    }
    private String enc(String s)throws Exception{return URLEncoder.encode(s,"UTF-8");}
    @Override protected void onResume(){
        super.onResume();
        if(reopenStreamsAfterPlayer)reopenStreamsAfterPlayer=false;
        if(returnFromTrailer||prefs.getBoolean(PREF_RETURN_TO_MOVIES_AFTER_TRAILER,false)){String savedPlaylist=prefs.getString(PREF_RETURN_PLAYLIST_NAME,prefs.getString("last_playlist_name",""));activeBrowseSection="Movies";if(currentPlaylist!=null&&currentStreams!=null){returnFromTrailer=false;prefs.edit().putBoolean(PREF_RETURN_TO_MOVIES_AFTER_TRAILER,false).remove(PREF_RETURN_PLAYLIST_NAME).putString("last_browse_section","Movies").apply();browsingScreen=true;showStreams(currentPlaylist,currentStreams);return;}if(!savedPlaylist.isEmpty()){for(Playlist playlist:playlists)if(playlist.name.equals(savedPlaylist)){returnFromTrailer=true;loadPlaylist(playlist);return;}}returnFromTrailer=true;}
        if(browsingSeriesDetail&&currentSeriesDetail!=null){
            // Rebuild the episode screen after returning from an episode player.
            // Keep the series detail view and selected browse section instead of
            // falling back to the live-channel browser.
            activeBrowseSection="Series";
            openSeries(currentSeriesDetail);
            return;
        }
        if(browsingScreen&&browsePanel!=null){resumeBrowsePlayback();refreshBrowsePreview();updateBrowseEpgSummary();new android.os.Handler(getMainLooper()).postDelayed(()->{if(browsingScreen&&!browsingSeriesDetail){resumeBrowsePlayback();refreshBrowsePreview();updateBrowseEpgSummary();}},500);new android.os.Handler(getMainLooper()).postDelayed(()->{if(browsingScreen&&!browsingSeriesDetail)updateBrowseEpgSummary();},1800);}
    }

    @Override public void onBackPressed(){
        if(browsingSeriesDetail){browsingSeriesDetail=false;browsingScreen=true;activeBrowseSection="Series";if(currentPlaylist!=null&&currentStreams!=null)showStreams(currentPlaylist,currentStreams);else super.onBackPressed();return;}
        if(browsingScreen){
            if("Live TV".equals(activeBrowseSection)){
                Intent in=new Intent(this,PlayerActivity.class);
                in.putExtra("keep_existing",true);
                // Mobile Back from browsing opens full-screen playback; TV mode is unchanged.
                in.putExtra("kind","Live TV");
                in.putExtra("url",sharedPlayer!=null&&sharedPlayer.getCurrentMediaItem()!=null&&sharedPlayer.getCurrentMediaItem().localConfiguration!=null?sharedPlayer.getCurrentMediaItem().localConfiguration.uri.toString():"");
                reopenStreamsAfterPlayer=true;
                startActivity(in);
            }else{
                // Movie and series playback should return to the immersive player,
                // not abandon the selected content and jump to Playlist Manager.
                String currentUrl="";
                if(sharedPlayer!=null&&sharedPlayer.getCurrentMediaItem()!=null&&sharedPlayer.getCurrentMediaItem().localConfiguration!=null)
                    currentUrl=sharedPlayer.getCurrentMediaItem().localConfiguration.uri.toString();
                if(!currentUrl.isEmpty()){
                    Intent in=new Intent(this,PlayerActivity.class);
                    in.putExtra("keep_existing",true);
                    in.putExtra("kind",activeBrowseSection);
                    in.putExtra("url",currentUrl);
                    reopenStreamsAfterPlayer=true;
                    startActivity(in);
                }else{
                    // A missing current media item must not discard the active
                    // playlist and send VOD playback back to Playlist Manager.
                    // Rebuild the current content browser whenever its data is
                    // still available, and restore the selected series detail.
                    if(currentPlaylist!=null&&currentStreams!=null){
                        browsingScreen=true;
                        if("Series".equals(activeBrowseSection)&&currentSeriesDetail!=null){
                            openSeries(currentSeriesDetail);
                        }else{
                            showStreams(currentPlaylist,currentStreams);
                        }
                    }else{
                        String savedPlaylist=prefs.getString("last_playlist_name","");
                        boolean restored=false;
                        if(!savedPlaylist.isEmpty()){
                            for(Playlist saved:playlists){
                                if(saved.name.equals(savedPlaylist)){
                                    browsingScreen=false;
                                    loadPlaylist(saved);
                                    restored=true;
                                    break;
                                }
                            }
                        }
                        if(!restored){
                            browsingScreen=false;
                            setContentView(playlistManagerView);
                        }
                    }
                }
            }
            return;
        }
        super.onBackPressed();
    }
    private void showStreams(Playlist p,ArrayList<Stream> streams){
        currentPlaylist=p;currentStreams=streams;
        if(streams.isEmpty()){toast(lastXtreamLoadError.isEmpty()?"No content found. Check playlist access and content permissions.":"No content found. "+lastXtreamLoadError);return;}
        LinearLayout panel=new LinearLayout(this);browsePanel=panel;panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(12,10,12,10);panel.setBackgroundColor(0xD9102946);browsePreviewHeight=getResources().getConfiguration().smallestScreenWidthDp>=600?380:280;
        if(browsePlayerView!=null && browsePlayerView.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)browsePlayerView.getParent()).removeView(browsePlayerView);
        browsePlayerView=new PlayerView(this);browsePlayerView.setUseController(true);browsePlayerView.setBackgroundColor(Color.BLACK);browsePlayerView.setPlayer(sharedPlayer);
        panel.addView(browsePlayerView,new LinearLayout.LayoutParams(-1,browsePreviewHeight));
        browseEpgSummary=text("Select a Live TV channel to see what is playing now.",13,0xffc9d9eb);browseEpgSummary.setPadding(8,5,8,8);panel.addView(browseEpgSummary,match(-2));
        TextView title=text(p.name+" — "+streams.size()+" items",19,Color.WHITE);title.setTypeface(null,1);panel.addView(title);
        String[] kinds={"Live TV","Movies","Series","Favorites"};Spinner section=new Spinner(this);section.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,kinds));panel.addView(section,match(48));
        EditText search=field("Search channels, movies or series",false);search.setSingleLine(true);search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);search.setFocusable(true);search.setFocusableInTouchMode(true);panel.addView(search,match(64));
        Spinner category=new Spinner(this);panel.addView(category,match(64));
        ScrollView sc=new ScrollView(this);LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);sc.addView(list);panel.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        TextView count=text("",12,0xff9ba9ba);panel.addView(count);
        final ArrayList<Stream> filtered=new ArrayList<>();final int[] shown={0};final boolean[] ready={false};
        Runnable render=()->{
            String kind=(String)section.getSelectedItem(),cat=(String)category.getSelectedItem(),q=search.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);activeBrowseSection=kind;prefs.edit().putString("last_browse_section",kind).apply();updateBrowseEpgSummary();
            filtered.clear();java.util.LinkedHashSet<String> gs=new java.util.LinkedHashSet<>();
            ArrayList<Stream> display=kind.equals("Series")?groupM3uSeries(streams):streams; for(Stream st:display)if((kind.equals("Favorites")?prefs.getStringSet("favorites",new java.util.HashSet<>()).contains(st.url):kind.equals(st.kind)))gs.add(st.group);
            ArrayList<String> options=new ArrayList<>();options.add("All categories");options.addAll(gs);
            if(!ready[0]||category.getAdapter()==null||category.getAdapter().getCount()!=options.size()){category.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,options));ready[0]=true;cat="All categories";}
            for(Stream st:display){boolean sectionOk=kind.equals("Favorites")?prefs.getStringSet("favorites",new java.util.HashSet<>()).contains(st.url):kind.equals(st.kind);if(sectionOk&&(cat.equals("All categories")||cat.equals(st.group))&&(q.isEmpty()||st.name.toLowerCase(java.util.Locale.ROOT).contains(q)||st.group.toLowerCase(java.util.Locale.ROOT).contains(q)||st.kind.toLowerCase(java.util.Locale.ROOT).contains(q)))filtered.add(st);}
            list.removeAllViews();shown[0]=Math.min(100,filtered.size());for(int i=0;i<shown[0];i++)addStreamRow(list,filtered.get(i));
            if(prefs.getInt("device_mode",0)==1){int first=list.getChildCount()>0?list.getChildAt(0).getId():View.NO_ID;if(first==View.NO_ID&&list.getChildCount()>0){first=View.generateViewId();list.getChildAt(0).setId(first);}if(first!=View.NO_ID)category.setNextFocusDownId(first);for(int i=0;i<list.getChildCount();i++){View item=list.getChildAt(i);if(item.getId()==View.NO_ID)item.setId(View.generateViewId());View star=item.findViewWithTag("favorite_control");if(star!=null){star.setNextFocusLeftId(item.getId());item.setNextFocusRightId(star.getId());star.setNextFocusDownId(i+1<list.getChildCount()?list.getChildAt(i+1).getId():View.NO_ID);}if(i>0)item.setNextFocusUpId(list.getChildAt(i-1).getId());if(i+1<list.getChildCount())item.setNextFocusDownId(list.getChildAt(i+1).getId());}}
            count.setText("Showing "+shown[0]+" of "+filtered.size()+" items");
            sc.setOnScrollChangeListener((View v,int sx,int sy,int ox,int oy)->{if(sy+sc.getHeight()>=list.getHeight()-120&&shown[0]<filtered.size()){int old=shown[0];shown[0]=Math.min(old+100,filtered.size());for(int j=old;j<shown[0];j++)addStreamRow(list,filtered.get(j));count.setText("Showing "+shown[0]+" of "+filtered.size()+" items");}});
        };
        browseRefresh=render;
        int restoreSection=java.util.Arrays.asList(kinds).indexOf(activeBrowseSection);if(restoreSection>=0)section.setSelection(restoreSection);
        section.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(android.widget.AdapterView<?> parent){}public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){ready[0]=false;render.run();}});
        category.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(android.widget.AdapterView<?> parent){}public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){if(ready[0])render.run();}});
        search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int n,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){render.run();}public void afterTextChanged(android.text.Editable e){}});
        if(prefs.getInt("device_mode",0)==1){section.setFocusable(true);section.setFocusableInTouchMode(true);search.setFocusable(true);search.setFocusableInTouchMode(true);category.setFocusable(true);category.setFocusableInTouchMode(true);section.setId(View.generateViewId());search.setId(View.generateViewId());category.setId(View.generateViewId());section.setNextFocusDownId(search.getId());search.setNextFocusUpId(section.getId());search.setNextFocusDownId(category.getId());category.setNextFocusUpId(search.getId());}
        int resumeIndex=java.util.Arrays.asList(kinds).indexOf(returnSection);if(resumeIndex>=0){section.setSelection(resumeIndex);returnSection="Live TV";}
        render.run();browsingScreen=true;setContentView(panel);
        if(autoResumeLastChannel){autoResumeLastChannel=false;final String savedUrl=prefs.getString("last_live_channel_url","");final String savedTitle=prefs.getString("last_live_channel_title","");Stream resume=null;for(Stream candidate:streams)if("Live TV".equals(candidate.kind)&&((!savedUrl.isEmpty()&&savedUrl.equals(candidate.url))||(!savedTitle.isEmpty()&&savedTitle.equals(candidate.name)))){resume=candidate;break;}if(resume==null)for(Stream candidate:streams)if("Live TV".equals(candidate.kind)){resume=candidate;break;}final Stream target=resume;if(target!=null)panel.postDelayed(()->{if(!isFinishing()){activeBrowseSection="Live TV";playStream(target);}},350);}
    }
    private void resumeBrowsePlayback(){
        if(sharedPlayer==null)return;
        try{
            if(sharedPlayer.getCurrentMediaItem()==null)return;
            if(sharedPlayer.getPlaybackState()==androidx.media3.common.Player.STATE_IDLE)sharedPlayer.prepare();
            if(sharedPlayer.getPlaybackState()==androidx.media3.common.Player.STATE_ENDED)sharedPlayer.seekTo(0);
            sharedPlayer.play();
        }catch(Exception ignored){}
    }
    private void refreshBrowsePreview(){
        if(browsePanel==null||sharedPlayer==null)return;
        if(browsePlayerView!=null){
            browsePlayerView.setPlayer(null);
            if(browsePlayerView.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)browsePlayerView.getParent()).removeView(browsePlayerView);
        }
        browsePlayerView=new PlayerView(this);
        browsePlayerView.setUseController(true);
        browsePlayerView.setBackgroundColor(Color.BLACK);
        browsePlayerView.setPlayer(sharedPlayer);
        browsePanel.addView(browsePlayerView,0,new LinearLayout.LayoutParams(-1,browsePreviewHeight));
        browsePlayerView.requestLayout();
    }
    private void updateBrowseEpgSummary(){
        if(browseEpgSummary==null)return;
        // Keep the current live-channel guide visible while browsing Movies and Series.
        // XMLTV loading and matching are intentionally unchanged.
        browseEpgSummary.setVisibility(View.VISIBLE);
        String url="";
        if(sharedPlayer!=null&&sharedPlayer.getCurrentMediaItem()!=null&&sharedPlayer.getCurrentMediaItem().localConfiguration!=null)url=sharedPlayer.getCurrentMediaItem().localConfiguration.uri.toString();
        String channel="Live TV",epgId="",streamId="";
        int index=liveChannelUrls.indexOf(url);
        if(index>=0){
            if(index<liveChannelTitles.size())channel=liveChannelTitles.get(index);
            if(index<liveChannelEpgIds.size())epgId=liveChannelEpgIds.get(index);
            if(index<liveProviderStreamIds.size())streamId=liveProviderStreamIds.get(index);
        }
        if((epgId.isEmpty()&&streamId.isEmpty())&&currentStreams!=null){
            for(Stream st:currentStreams)if("Live TV".equals(st.kind)&&st.url.equals(url)){
                channel=st.name;epgId=st.epgId==null?"":st.epgId;streamId=st.providerStreamId==null?"":st.providerStreamId;break;
            }
        }
        if(url.isEmpty()){browseEpgSummary.setText("Select a Live TV channel to see what's playing now.");return;}
        ArrayList<EpgProgram> programs=epgId.isEmpty()?null:epgByChannel.get(epgId);
        if(programs==null&&!streamId.isEmpty())programs=epgByChannel.get(streamId);
        long now=System.currentTimeMillis();
        if(programs!=null)for(EpgProgram program:programs)if(program.start<=now&&program.end>now){
            String time=new SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date(program.start))+" – "+new SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date(program.end));
            browseEpgSummary.setText(channel+"  •  NOW "+time+"\n"+program.title+(program.description==null||program.description.trim().isEmpty()?"":"\n"+program.description));
            return;
        }
        browseEpgSummary.setText(channel+"  •  Now playing information unavailable");
    }
    private void playStream(Stream st){
        if(sharedPlayer==null)sharedPlayer=new ExoPlayer.Builder(getApplicationContext()).build();
        if("Live TV".equals(st.kind)){
            liveChannelUrls.clear();liveChannelTitles.clear();liveChannelGroups.clear();liveChannelEpgIds.clear();liveChannelEpgNames.clear();liveProviderStreamIds.clear();
            for(Stream channel:currentStreams){if("Live TV".equals(channel.kind)){liveChannelUrls.add(channel.url);liveChannelTitles.add(channel.name);liveChannelGroups.add(channel.group);liveChannelEpgIds.add(channel.epgId==null?"":channel.epgId);liveChannelEpgNames.add(channel.epgName==null?"":channel.epgName);liveProviderStreamIds.add(channel.providerStreamId==null?"":channel.providerStreamId);}}
            liveChannelUrls.trimToSize();liveChannelTitles.trimToSize();liveChannelGroups.trimToSize();liveChannelEpgIds.trimToSize();liveChannelEpgNames.trimToSize();liveProviderStreamIds.trimToSize();
        }
        playUrl(st.url,st.name);
    }
    private void playUrl(String url,String title){
        if(sharedPlayer==null)sharedPlayer=new ExoPlayer.Builder(getApplicationContext()).build();
        MediaItem item=new MediaItem.Builder().setUri(url).setMediaMetadata(new MediaMetadata.Builder().setTitle(title).build()).build();
        sharedPlayer.setMediaItem(item);sharedPlayer.prepare();sharedPlayer.play();
        returnSection=activeBrowseSection;Intent playback=new Intent(this,PlayerActivity.class);playback.putExtra("keep_existing",true);playback.putExtra("kind",activeBrowseSection);playback.putExtra("url",url);int channelIndex=liveChannelUrls.indexOf(url);if("Live TV".equals(activeBrowseSection)&&channelIndex>=0){playback.putExtra("channel_index",channelIndex);prefs.edit().putString("last_live_channel_url",url).putString("last_live_channel_title",title).putInt("last_live_channel_index",channelIndex).apply();}startActivity(playback);
    }
    private ArrayList<EpgProgram> findEpgById(String value){
        if(value==null||value.trim().isEmpty())return null;
        String wanted=value.trim();
        ArrayList<EpgProgram> found=epgByChannel.get(wanted);
        if(found!=null&&!found.isEmpty())return found;
        for(java.util.Map.Entry<String,ArrayList<EpgProgram>> entry:epgByChannel.entrySet())
            if(entry.getKey()!=null&&entry.getKey().trim().equalsIgnoreCase(wanted)&&entry.getValue()!=null&&!entry.getValue().isEmpty())return entry.getValue();
        return null;
    }
    private ArrayList<EpgProgram> findEpgByName(String value){
        String wanted=normalizeEpgName(value);
        if(wanted.isEmpty())return null;
        ArrayList<EpgProgram> found=epgByChannel.get("name:"+wanted);
        if(found!=null&&!found.isEmpty())return found;
        for(java.util.Map.Entry<String,ArrayList<EpgProgram>> entry:epgByChannel.entrySet()){
            String key=entry.getKey();
            if(key==null||!key.startsWith("name:")||entry.getValue()==null||entry.getValue().isEmpty())continue;
            String candidate=normalizeEpgName(key.substring(5));
            if(candidate.equals(wanted)||candidate.endsWith(" "+wanted)||wanted.endsWith(" "+candidate))return entry.getValue();
        }
        return null;
    }
    private EpgProgram currentProgramForStream(Stream st){
        if(st==null)return null;
        ArrayList<EpgProgram> programs=findEpgById(st.epgId);
        if(programs==null)programs=findEpgById(st.providerStreamId);
        if(programs==null)programs=findEpgByName(st.epgName);
        if(programs==null)programs=findEpgByName(st.name);
        if(programs==null||programs.isEmpty())return null;
        long now=System.currentTimeMillis();EpgProgram upcoming=null;
        for(EpgProgram p:programs){if(p.start<=now&&p.end>now)return p;if(p.start>now&&(upcoming==null||p.start<upcoming.start))upcoming=p;}
        return upcoming;
    }
    private void showTranslucentDialog(AlertDialog dialog){dialog.setOnShowListener(v->{if(dialog.getWindow()!=null)dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xB810243D));});dialog.show();}
    private void showFavoriteAction(Stream st){boolean saved=prefs.getStringSet("favorites",new java.util.HashSet<>()).contains(st.url);showTranslucentDialog(new AlertDialog.Builder(this).setTitle(st.name).setItems(new String[]{saved?"Remove from Favorites":"Add to Favorites"},(d,w)->{java.util.HashSet<String> f=new java.util.HashSet<>(prefs.getStringSet("favorites",new java.util.HashSet<>()));if(saved)f.remove(st.url);else f.add(st.url);prefs.edit().putStringSet("favorites",f).apply();toast(saved?"Removed from Favorites":"Added to Favorites");if("Favorites".equals(activeBrowseSection)&&currentPlaylist!=null&&currentStreams!=null)showStreams(currentPlaylist,currentStreams);}).create());}
    private void addStreamRow(LinearLayout list,Stream st){
        boolean live="Live TV".equals(st.kind);
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(8,5,8,5);
        row.setFocusable(true);row.setFocusableInTouchMode(true);row.setClickable(true);
        row.setBackground(focusBackground(false));
        row.setOnFocusChangeListener((v,focused)->row.setBackground(focusBackground(focused)));
        row.setOnClickListener(v->{if("Series".equals(st.kind))openSeries(st);else if("Movies".equals(st.kind))openMovieDetails(st);else playStream(st);});
        ImageView poster=new ImageView(this);poster.setScaleType(ImageView.ScaleType.CENTER_CROP);poster.setBackgroundColor(0xff26364a);int posterWidth=live?76:100;int posterHeight=live?94:138;LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(posterWidth,posterHeight);pp.rightMargin=12;row.addView(poster,pp);loadArtwork(st.artwork,poster,st.kind);
        LinearLayout details=new LinearLayout(this);details.setOrientation(LinearLayout.VERTICAL);details.setGravity(Gravity.CENTER_VERTICAL);row.addView(details,new LinearLayout.LayoutParams(0,-2,1));
        TextView item=text(st.name,15,Color.WHITE);item.setPadding(4,5,4,4);details.addView(item,match(-2));
        EpgProgram program=currentProgramForStream(st);
        if(program!=null){
            String schedule=((program.start<=System.currentTimeMillis()&&program.end>System.currentTimeMillis())?"NOW  ":"NEXT  ")+new SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date(program.start))+" – "+new SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date(program.end))+"  •  "+program.title;
            TextView epg=text(schedule,12,0xff83d7ef);epg.setMaxLines(2);epg.setEllipsize(android.text.TextUtils.TruncateAt.END);epg.setPadding(4,1,4,4);details.addView(epg,match(-2));
            if(program.description!=null&&!program.description.trim().isEmpty()){
                TextView desc=text(program.description,11,0xffb8c9dc);desc.setMaxLines(3);desc.setEllipsize(android.text.TextUtils.TruncateAt.END);desc.setPadding(4,0,4,3);details.addView(desc,match(-2));
            }
        }else if("Series".equals(st.kind)){
            TextView description=text(st.description==null||st.description.trim().isEmpty()?"Loading description…":st.description,11,0xffb8c9dc);
            description.setMaxLines(3);description.setEllipsize(android.text.TextUtils.TruncateAt.END);description.setPadding(4,1,4,4);details.addView(description,match(-2));
            loadBrowseDescription(st,description);
        }else if(live){
            TextView epg=text("Guide information unavailable",12,0xff83d7ef);epg.setPadding(4,1,4,4);details.addView(epg,match(-2));
        }
        item.setFocusable(false);poster.setFocusable(false);
        item.setOnClickListener(v->row.performClick());poster.setOnClickListener(v->row.performClick());
        row.setOnLongClickListener(v->{int mode=prefs.getInt("device_mode",0);if(mode==1){showFavoriteAction(st);return true;}if(mode==0&&live){showFavoriteAction(st);return true;}return false;});final boolean[] favoriteLongPressHandled={false};row.setOnKeyListener((v,key,event)->{if(prefs.getInt("device_mode",0)!=1||(key!=android.view.KeyEvent.KEYCODE_DPAD_CENTER&&key!=android.view.KeyEvent.KEYCODE_ENTER))return false;if(event.getAction()==android.view.KeyEvent.ACTION_DOWN&&event.getRepeatCount()>0){if(!favoriteLongPressHandled[0]){favoriteLongPressHandled[0]=true;showFavoriteAction(st);}return true;}if(event.getAction()==android.view.KeyEvent.ACTION_UP){favoriteLongPressHandled[0]=false;}return favoriteLongPressHandled[0];});
        list.addView(row);
    }
    private void showBrowseFallback(Stream st,TextView target){
        if("Series".equals(st.kind)){target.setVisibility(View.GONE);return;}
        target.setText(st.descriptionLoaded?"Movie description is not available.":"Looking up movie synopsis…");target.setTextColor(0xffc9d9eb);target.setTypeface(null,0);target.setVisibility(View.VISIBLE);target.setOnClickListener(null);
        if(!st.descriptionLoading&&!st.descriptionLoaded){
            st.descriptionLoading=true;
            io.execute(()->{
                String synopsis=fetchOnlineMovieSynopsis(st.name);
                st.description=synopsis;st.descriptionLoaded=true;st.descriptionLoading=false;
                runOnUiThread(()->{if(target.getWindowToken()!=null){target.setText(synopsis.isEmpty()?"Movie description is not available.":synopsis);target.setVisibility(View.VISIBLE);target.setOnClickListener(null);}});
            });
        }
    }
    private String fetchOnlineMovieSynopsis(String movieName){
        try{
            String query=movieName+" film";
            String searchUrl="https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch="+enc(query)+"&format=json&srlimit=6";
            JSONObject search=new JSONObject(get(searchUrl));
            JSONArray results=search.optJSONObject("query").optJSONArray("search");
            if(results==null||results.length()==0)return "";
            String selected=results.getJSONObject(0).optString("title","");
            for(int i=0;i<results.length();i++){
                String candidate=results.getJSONObject(i).optString("title","");
                String lower=candidate.toLowerCase(Locale.ROOT);
                if(lower.contains(movieName.toLowerCase(Locale.ROOT))&&(lower.contains("(film)")||lower.contains("film"))){selected=candidate;break;}
            }
            if(selected.isEmpty())return "";
            String sectionsUrl="https://en.wikipedia.org/w/api.php?action=parse&page="+enc(selected)+"&prop=sections&format=json";
            JSONObject parsed=new JSONObject(get(sectionsUrl)).optJSONObject("parse");
            if(parsed==null)return "";
            JSONArray sections=parsed.optJSONArray("sections");String sectionIndex="";
            if(sections!=null)for(int i=0;i<sections.length();i++){
                JSONObject section=sections.getJSONObject(i);String title=section.optString("line","").toLowerCase(Locale.ROOT);
                if(title.equals("plot")||title.equals("synopsis")||title.equals("story")){sectionIndex=section.optString("index","");break;}
            }
            String extractUrl="https://en.wikipedia.org/w/api.php?action=query&prop=extracts&explaintext=1&format=json&titles="+enc(selected)+(sectionIndex.isEmpty()?"&exintro=1":"&exsection="+enc(sectionIndex));
            JSONObject pages=new JSONObject(get(extractUrl)).optJSONObject("query").optJSONObject("pages");
            if(pages==null)return "";
            java.util.Iterator<String> keys=pages.keys();if(!keys.hasNext())return "";
            String text=pages.getJSONObject(keys.next()).optString("extract","").trim();
            if(text.isEmpty())return "";
            if(text.length()>1800)text=text.substring(0,1800).trim();
            return text;
        }catch(Exception ignored){return "";}
    }
    private String fetchProviderMovieSynopsis(Stream movie){
        try{
            if(movie.server==null||movie.server.isEmpty())return "";
            String id=movie.providerStreamId;
            if(id==null||id.trim().isEmpty())return "";
            String address=movie.server+"/player_api.php?username="+enc(movie.user)+"&password="+enc(movie.pass)+"&action=get_vod_info&vod_id="+enc(id);
            JSONObject response=new JSONObject(get(address));
            JSONObject info=response.optJSONObject("info");if(info==null)info=response;
            String plot=info.optString("plot",info.optString("description","")).trim();
            if(plot.equalsIgnoreCase("null"))return "";
            return plot;
        }catch(Exception ignored){return "";}
    }
    private void loadBrowseDescription(Stream st,TextView target){
        if(st.descriptionLoaded){
            if(st.description==null||st.description.trim().isEmpty())showBrowseFallback(st,target);
            else{target.setText(st.description);target.setVisibility(View.VISIBLE);target.setOnClickListener(null);}
            return;
        }
        if(st.descriptionLoading)return;
        st.descriptionLoading=true;
        io.execute(()->{
            String plot="";
            if("Series".equals(st.kind)){
                try{
                    if(st.server!=null&&!st.server.isEmpty()){
                        String id=st.seriesId!=null&&!st.seriesId.isEmpty()?st.seriesId:st.providerStreamId;
                        String address=st.server+"/player_api.php?username="+enc(st.user)+"&password="+enc(st.pass)+"&action=get_series_info&series_id="+enc(id);
                        JSONObject response=new JSONObject(get(address));
                        JSONObject info=response.optJSONObject("info");if(info==null)info=response;
                        plot=info.optString("plot",info.optString("description","")).trim();
                    }
                }catch(Exception ignored){}
            }else{
                plot=fetchProviderMovieSynopsis(st);
                if(plot.isEmpty())plot=fetchOnlineMovieSynopsis(st.name);
            }
            final String result=plot;
            st.description=result;st.descriptionLoaded=true;st.descriptionLoading=false;
            runOnUiThread(()->{if(target.getWindowToken()!=null){if(result.isEmpty()&&"Series".equals(st.kind))target.setVisibility(View.GONE);else{target.setText(result.isEmpty()?"Movie description is not available.":result);target.setVisibility(View.VISIBLE);target.setOnClickListener(null);}}});
        });
    }
    private void loadArtwork(String address,ImageView view,String kind){
        if(address==null||address.trim().isEmpty()){view.setImageDrawable(null);return;}
        view.setTag(address);io.execute(()->{try{
            HttpURLConnection con=(HttpURLConnection)new URL(address).openConnection();con.setConnectTimeout(10000);con.setReadTimeout(15000);con.setRequestProperty("User-Agent","GeeSat/1.0");
            Bitmap bitmap=null;
            try{
                java.io.InputStream input=con.getInputStream();
                BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeStream(input,null,bounds);input.close();
                int sample=1;while(bounds.outWidth/sample>192||bounds.outHeight/sample>256)sample*=2;
                HttpURLConnection imageCon=(HttpURLConnection)new URL(address).openConnection();imageCon.setConnectTimeout(10000);imageCon.setReadTimeout(15000);imageCon.setRequestProperty("User-Agent","GeeSat/1.0");
                try{BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=sample;opts.inPreferredConfig=Bitmap.Config.RGB_565;bitmap=BitmapFactory.decodeStream(imageCon.getInputStream(),null,opts);}finally{imageCon.disconnect();}
            }finally{con.disconnect();}
            if(bitmap!=null){Bitmap result=bitmap;runOnUiThread(()->{if(address.equals(view.getTag()))view.setImageBitmap(result);else result.recycle();});}
        }catch(Exception ignored){}});
    }
    private ArrayList<Stream> groupM3uSeries(ArrayList<Stream> source){
        java.util.LinkedHashMap<String,Stream> folders=new java.util.LinkedHashMap<>();
        for(Stream st:source){
            if(!"Series".equals(st.kind)||st.seriesId!=null)continue;
            String show=st.name; String up=show.toUpperCase(java.util.Locale.ROOT); int p=up.indexOf(" S");
            if(p>0)show=show.substring(0,p).trim();
            String key=st.group+"|"+show.toLowerCase(java.util.Locale.ROOT); Stream folder=folders.get(key);
            if(folder==null){folder=new Stream(show,st.url,st.group,"Series");folder.episodes=new ArrayList<>();folder.artwork=st.artwork;folders.put(key,folder);}
            folder.episodes.add(st);
        }
        ArrayList<Stream> out=new ArrayList<>();for(Stream st:source)if(!"Series".equals(st.kind))out.add(st);out.addAll(folders.values());return out;
    }
    private void openMovieDetails(Stream movie){
        EpgProgram liveProgram=currentProgramForStream(movie);
        if(liveProgram!=null){
            String time=new SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date(liveProgram.start))+" – "+new SimpleDateFormat("h:mm a",Locale.getDefault()).format(new Date(liveProgram.end));
            String details="NOW / "+time+"\\n\\n"+liveProgram.title+(liveProgram.description==null||liveProgram.description.trim().isEmpty()?"":"\\n\\n"+liveProgram.description);
            showTranslucentDialog(new AlertDialog.Builder(this).setTitle(movie.name).setMessage(details).setNegativeButton("CLOSE",null).setPositiveButton("PLAY",(d,w)->playStream(movie)).create());
            return;
        }
        toast("Loading movie description…");
        io.execute(()->{
            String plot=fetchProviderMovieSynopsis(movie);
            if(plot.isEmpty())plot=fetchOnlineMovieSynopsis(movie.name);
            String details=plot.isEmpty()?"Movie description is not available.":plot;
            final String result=details;
            runOnUiThread(()->showTranslucentDialog(new AlertDialog.Builder(this)
                .setTitle(movie.name)
                .setMessage(result)
                .setNegativeButton("CLOSE",null)
                .setPositiveButton("PLAY",(d,w)->playStream(movie))
                .create()));
        });
    }
    private void addSeriesBackButton(LinearLayout box,Stream series){Button back=new Button(this);back.setText("‹  BACK TO SERIES");back.setAllCaps(false);back.setTextColor(Color.WHITE);back.setBackgroundColor(MINT);back.setOnClickListener(v->{browsingSeriesDetail=false;currentSeriesDetail=null;activeBrowseSection="Series";returnSection="Series";if(currentPlaylist!=null&&currentStreams!=null)showStreams(currentPlaylist,currentStreams);else onBackPressed();});box.addView(back,0,new LinearLayout.LayoutParams(-1,48));}
    private void openSeries(Stream series){
        browsingSeriesDetail=true;
        currentSeriesDetail=series;
        activeBrowseSection="Series";
        returnSection="Series";
        if(series.episodes!=null){
            LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
            addSeriesBackButton(box,series);
            ScrollView sc=new ScrollView(this);LinearLayout rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);sc.addView(rows);box.addView(sc);
            for(Stream ep:series.episodes){TextView item=text(ep.name,15,Color.WHITE);item.setPadding(10,14,10,14);item.setFocusable(true);item.setFocusableInTouchMode(true);item.setClickable(true);item.setBackground(focusBackground(false));item.setOnFocusChangeListener((v,focused)->item.setBackground(focusBackground(focused)));rows.addView(item,match(-2));item.setOnClickListener(v->playUrl(ep.url,ep.name));}
            if(browsePlayerView!=null && browsePlayerView.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)browsePlayerView.getParent()).removeView(browsePlayerView);browsePlayerView=new PlayerView(this);browsePlayerView.setUseController(true);browsePlayerView.setBackgroundColor(Color.BLACK);browsePlayerView.setPlayer(sharedPlayer);box.addView(browsePlayerView,0,new LinearLayout.LayoutParams(-1,210));browsingScreen=true;setContentView(box);return;
        }
        toast("Loading "+series.name+"…");
        io.execute(()->{
            try{
                String address=series.server+"/player_api.php?username="+enc(series.user)+"&password="+enc(series.pass)+"&action=get_series_info&series_id="+enc(series.seriesId);
                JSONObject info=new JSONObject(get(address));JSONObject episodes=info.optJSONObject("episodes");
                if(episodes==null)throw new Exception("This series has no episode list from the provider.");
                ArrayList<String> seasons=new ArrayList<>();java.util.Iterator<String> keys=episodes.keys();while(keys.hasNext())seasons.add(keys.next());
                java.util.Collections.sort(seasons,(a,b)->{try{return Integer.compare(Integer.parseInt(a),Integer.parseInt(b));}catch(Exception e){return a.compareTo(b);}});
                JSONObject seriesInfo=info.optJSONObject("info");if(seriesInfo==null)seriesInfo=info;final JSONObject details=seriesInfo;runOnUiThread(()->showSeriesEpisodes(series,episodes,seasons,details));
            }catch(Exception e){runOnUiThread(()->toast("Could not load episodes: "+e.getMessage()));}
        });
    }
    private void showSeriesEpisodes(Stream series,JSONObject episodes,ArrayList<String> seasons,JSONObject details){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(12,10,12,10);box.setBackgroundColor(PANEL);
        addSeriesBackButton(box,series);
        if(browsePlayerView!=null && browsePlayerView.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)browsePlayerView.getParent()).removeView(browsePlayerView);browsePlayerView=new PlayerView(this);browsePlayerView.setUseController(true);browsePlayerView.setBackgroundColor(Color.BLACK);browsePlayerView.setPlayer(sharedPlayer);box.addView(browsePlayerView,new LinearLayout.LayoutParams(-1,210));
        TextView heading=text(series.name,19,Color.WHITE);heading.setTypeface(null,1);box.addView(heading);
        String plot=details==null?"":details.optString("plot",details.optString("description",""));
        String genre=details==null?"":details.optString("genre","");
        String released=details==null?"":details.optString("releaseDate",details.optString("releasedate",""));
        String rating=details==null?"":details.optString("rating","");
        String summary=plot==null?"":plot.trim();
        if(summary.isEmpty())summary="Description not provided by provider.";
        if(genre!=null&&!genre.trim().isEmpty())summary+="\n\nGenre: "+genre;
        if(released!=null&&!released.trim().isEmpty())summary+="\nRelease: "+released;
        if(rating!=null&&!rating.trim().isEmpty())summary+="\nRating: "+rating;
        TextView description=text(summary,13,0xffc9d9eb);description.setPadding(4,6,4,10);box.addView(description,match(-2));
        Spinner season=new Spinner(this);season.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,seasons));box.addView(season,match(48));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.setFocusable(false);scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);LinearLayout rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);rows.setFocusable(false);scroll.addView(rows,new ScrollView.LayoutParams(-1,-2));box.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        Runnable render=()->{
            rows.removeAllViews();String key=(String)season.getSelectedItem();JSONArray list=episodes.optJSONArray(key);if(list==null)return;
            for(int i=0;i<list.length();i++){JSONObject ep=list.optJSONObject(i);if(ep==null)continue;String id=ep.optString("id");String ext=ep.optString("container_extension","mp4");String label=ep.optString("title","Episode "+ep.optString("episode_num",String.valueOf(i+1)));String url=(series.streamBase==null||series.streamBase.isEmpty()?series.server:series.streamBase)+"/series/"+android.net.Uri.encode(series.user)+"/"+android.net.Uri.encode(series.pass)+"/"+android.net.Uri.encode(id)+"."+ext;
                TextView item=text("▶  "+label,15,Color.WHITE);item.setPadding(8,14,8,14);item.setFocusable(true);item.setFocusableInTouchMode(true);item.setClickable(true);item.setBackground(focusBackground(false));item.setOnFocusChangeListener((v,focused)->{item.setBackground(focusBackground(focused));if(focused){int top=item.getTop(),bottom=item.getBottom();if(top<scroll.getScrollY())scroll.smoothScrollTo(0,top);else if(bottom>scroll.getScrollY()+scroll.getHeight())scroll.smoothScrollTo(0,bottom-scroll.getHeight());}});rows.addView(item,match(-2));item.setOnClickListener(v->playUrl(url,series.name+" — "+label));item.setOnKeyListener((v,keyCode,event)->{if((keyCode==KeyEvent.KEYCODE_DPAD_CENTER||keyCode==KeyEvent.KEYCODE_ENTER||keyCode==KeyEvent.KEYCODE_NUMPAD_ENTER)&&event.getAction()==KeyEvent.ACTION_UP){v.performClick();return true;}return false;});
            }
        };
        season.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(android.widget.AdapterView<?> p){}public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long id){render.run();}});
        render.run();browsingScreen=true;setContentView(box);scroll.post(()->{if(rows.getChildCount()>0){View first=rows.getChildAt(0);first.setFocusable(true);first.requestFocus();}});
    }
    private String safeEncode(String s){try{return enc(s);}catch(Exception e){return s;}}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void stopAllPlayback(){
        try{if(sharedCastPlayer!=null){sharedCastPlayer.pause();sharedCastPlayer.stop();}}catch(Exception ignored){}
        try{if(sharedPlayer!=null){sharedPlayer.pause();sharedPlayer.stop();}}catch(Exception ignored){}
    }
    @Override protected void onStop(){if(isFinishing())stopAllPlayback();super.onStop();}
    @Override protected void onDestroy(){if(isFinishing())stopAllPlayback();io.shutdownNow();super.onDestroy();}
}

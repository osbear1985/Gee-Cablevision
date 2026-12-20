package com.geesat.player;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private final int BG=Color.rgb(7,11,19), PANEL=Color.rgb(20,29,43), MINT=Color.rgb(57,245,197);
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final ArrayList<Playlist> playlists=new ArrayList<>();
    private LinearLayout root, savedBox;
    private EditText name, server, username, password;
    private Spinner type;
    private SharedPreferences prefs;

    static class Playlist {
        String name,type,server,user,pass;
        Playlist(String n,String t,String s,String u,String p){name=n;type=t;server=s;user=u;pass=p;}
        JSONObject json() throws Exception { JSONObject o=new JSONObject();o.put("name",name);o.put("type",type);o.put("server",server);o.put("user",user);o.put("pass",pass);return o; }
    }
    static class Stream { String name,url; Stream(String n,String u){name=n;url=u;} }

    @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);prefs=getSharedPreferences("geesat_playlists",MODE_PRIVATE);buildUi();restore();}
    private TextView text(String s,int size,int color){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);return v;}
    private EditText field(String hint,boolean secret){EditText e=new EditText(this);e.setSingleLine(true);e.setTextColor(Color.WHITE);e.setHintTextColor(0xff9ba9ba);e.setHint(hint);e.setTextSize(15);e.setPadding(16,7,16,7);e.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff526477));if(secret)e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);return e;}
    private void buildUi(){
        ScrollView scroll=new ScrollView(this);root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(22,20,22,30);root.setBackgroundColor(BG);scroll.addView(root);setContentView(scroll);
        TextView logo=text("GEE SAT",30,MINT);logo.setGravity(Gravity.CENTER);logo.setTypeface(null,1);root.addView(logo);
        TextView sub=text("PLAYLIST MANAGER",12,0xff9ba9ba);sub.setGravity(Gravity.CENTER);root.addView(sub);
        space(18);TextView h=text("Add Playlist",22,Color.WHITE);h.setTypeface(null,1);root.addView(h);
        name=field("Playlist name",false);addField(name);
        type=new Spinner(this);String[] choices={"Xtream Codes","M3U URL"};type.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,choices));root.addView(type,new LinearLayout.LayoutParams(-1,52));
        server=field("Server URL or M3U playlist URL",false);addField(server);
        username=field("Username (Xtream only)",false);addField(username);
        password=field("Password (Xtream only)",true);addField(password);
        Button add=button("ADD PLAYLIST");add.setOnClickListener(v->savePlaylist());root.addView(add,match(52));space(22);
        TextView sh=text("Your Playlists",21,Color.WHITE);sh.setTypeface(null,1);root.addView(sh);space(8);
        savedBox=new LinearLayout(this);savedBox.setOrientation(LinearLayout.VERTICAL);root.addView(savedBox);
        TextView note=text("Add an Xtream Codes server or an M3U playlist URL. Saved playlists remain on this device.",12,0xff9ba9ba);note.setPadding(0,20,0,0);root.addView(note);
    }
    private void addField(EditText e){LinearLayout.LayoutParams lp=match(52);lp.topMargin=7;root.addView(e,lp);}
    private LinearLayout.LayoutParams match(int h){return new LinearLayout.LayoutParams(-1,h);}
    private void space(int h){View v=new View(this);root.addView(v,match(h));}
    private Button button(String s){Button b=new Button(this);b.setText(s);b.setTextColor(BG);b.setTextSize(14);b.setTypeface(null,1);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(MINT));return b;}
    private void savePlaylist(){
        String n=name.getText().toString().trim(),t=type.getSelectedItem().toString(),s=server.getText().toString().trim(),u=username.getText().toString().trim(),p=password.getText().toString();
        if(n.isEmpty())n="Playlist "+(playlists.size()+1);
        if(!(s.startsWith("http://")||s.startsWith("https://"))){toast("Enter a complete URL beginning with http:// or https://");return;}
        if(t.startsWith("Xtream")&&(u.isEmpty()||p.isEmpty())){toast("Enter the Xtream username and password.");return;}
        playlists.add(new Playlist(n,t,s,u,p));persist();renderSaved();name.setText("");server.setText("");username.setText("");password.setText("");toast("Playlist added.");
    }
    private void restore(){try{JSONArray a=new JSONArray(prefs.getString("items","[]"));for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);playlists.add(new Playlist(o.optString("name"),o.optString("type"),o.optString("server"),o.optString("user"),o.optString("pass")));}}catch(Exception ignored){}renderSaved();}
    private void persist(){try{JSONArray a=new JSONArray();for(Playlist p:playlists)a.put(p.json());prefs.edit().putString("items",a.toString()).apply();}catch(Exception ignored){}}
    private void renderSaved(){
        savedBox.removeAllViews();
        if(playlists.isEmpty()){TextView empty=text("No playlists added yet.",14,0xff9ba9ba);savedBox.addView(empty);return;}
        for(int i=0;i<playlists.size();i++){
            final int index=i; Playlist p=playlists.get(i);
            LinearLayout card=new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(12,8,12,8); card.setBackgroundColor(PANEL);
            LinearLayout.LayoutParams cp=match(-2); cp.topMargin=8; savedBox.addView(card,cp);
            TextView label=text(p.name+"\\n"+(p.type.startsWith("Xtream")?"Xtream Codes":"M3U playlist"),15,Color.WHITE); label.setTypeface(null,1); card.addView(label,match(-2));
            LinearLayout actions=new LinearLayout(this); actions.setOrientation(LinearLayout.HORIZONTAL); actions.setGravity(Gravity.CENTER_VERTICAL); card.addView(actions,match(48));
            Button open=button("OPEN"); open.setTextSize(12); LinearLayout.LayoutParams op=new LinearLayout.LayoutParams(0,44,1); op.rightMargin=5; actions.addView(open,op); open.setOnClickListener(v->loadPlaylist(playlists.get(index)));
            Button edit=button("EDIT"); edit.setTextSize(12); edit.setTextColor(Color.WHITE); edit.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff40516a)); LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(0,44,1); ep.rightMargin=5; actions.addView(edit,ep); edit.setOnClickListener(v->{Playlist selected=playlists.remove(index);name.setText(selected.name);server.setText(selected.server);username.setText(selected.user);password.setText(selected.pass);type.setSelection(selected.type.startsWith("Xtream")?0:1);persist();renderSaved();toast("Edit the details above, then tap ADD PLAYLIST.");});
            Button del=button("REMOVE"); del.setTextSize(12); del.setTextColor(Color.WHITE); del.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff713b48)); actions.addView(del,new LinearLayout.LayoutParams(0,44,1)); del.setOnClickListener(v->new AlertDialog.Builder(this).setMessage("Remove "+p.name+"?").setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->{playlists.remove(index);persist();renderSaved();}).show());
        }
    }
    private void loadPlaylist(Playlist p){
        toast("Loading "+p.name+"…");
        io.execute(()->{try{ArrayList<Stream> streams=p.type.startsWith("Xtream")?loadXtream(p):loadM3u(p);runOnUiThread(()->showStreams(p,streams));}catch(Exception e){runOnUiThread(()->toast("Could not load playlist: "+e.getMessage()));}});
    }
    private ArrayList<Stream> loadXtream(Playlist p)throws Exception{
        String q="username="+enc(p.user)+"&password="+enc(p.pass)+"&action=get_live_streams";
        String body=get(p.server.replaceAll("/+$","")+"/player_api.php?"+q);JSONArray a=new JSONArray(body);ArrayList<Stream> out=new ArrayList<>();
        for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);String id=o.optString("stream_id"),ext=o.optString("container_extension","m3u8");if(ext.isEmpty())ext="m3u8";String url=p.server.replaceAll("/+$","")+"/live/"+enc(p.user)+"/"+enc(p.pass)+"/"+id+"."+ext;out.add(new Stream(o.optString("name","Channel "+(i+1)),url));}return out;
    }
    private ArrayList<Stream> loadM3u(Playlist p)throws Exception{
        String body=get(p.server);String[] lines=body.split("\\r?\\n");ArrayList<Stream> out=new ArrayList<>();String title="Channel";
        for(String line:lines){line=line.trim();if(line.startsWith("#EXTINF")){int comma=line.lastIndexOf(',');if(comma>=0)title=line.substring(comma+1).trim();}else if(!line.isEmpty()&&!line.startsWith("#")){out.add(new Stream(title,line));title="Channel";}}return out;
    }
    private String get(String address)throws Exception{HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setRequestProperty("User-Agent","GeeSat/1.0");try{int code=c.getResponseCode();if(code<200||code>=300)throw new Exception("HTTP "+code);BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream()));StringBuilder b=new StringBuilder();String line;while((line=r.readLine())!=null)b.append(line).append('\n');r.close();return b.toString();}finally{c.disconnect();}}
    private String enc(String s)throws Exception{return URLEncoder.encode(s,"UTF-8");}
    private void showStreams(Playlist p,ArrayList<Stream> streams){
        if(streams.isEmpty()){toast("No channels found in this playlist.");return;}
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(14,10,14,10);panel.setBackgroundColor(PANEL);
        TextView title=text(p.name+" — "+streams.size()+" channels",19,Color.WHITE);title.setTypeface(null,1);panel.addView(title);
        ScrollView sc=new ScrollView(this);LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);sc.addView(list);panel.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        for(Stream st:streams){TextView item=text("▶  "+st.name,15,Color.WHITE);item.setPadding(10,13,10,13);item.setOnClickListener(v->{Intent in=new Intent(this,PlayerActivity.class);in.putExtra("url",st.url);in.putExtra("title",st.name);startActivity(in);});list.addView(item);}
        new AlertDialog.Builder(this).setView(panel).setPositiveButton("Close",null).show();
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
}

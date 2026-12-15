package com.geecablevision

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import com.geecablevision.data.api.*
import com.geecablevision.player.GeePlayerActivity
import com.geecablevision.security.ProfileStore
import coil.compose.AsyncImage
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

private val Night = Color(0xFF080B12)
private val Card = Color(0xFF141D2B)
private val Glow = Color(0xFF39F5C5)
private val Soft = Color(0xFF9BA9BA)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary=Glow, background=Night, surface=Card)) { GeeApp() } }
    }
}

@HiltViewModel
class GeeViewModel @Inject constructor(
    private val repository: XtreamRepository,
    private val profiles: ProfileStore
) : ViewModel() {
    var server by mutableStateOf("")
    var user by mutableStateOf("")
    var pass by mutableStateOf("")
    var signedIn by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var error by mutableStateOf("")
    var section by mutableStateOf("Movies")
    var search by mutableStateOf("")
    var streams by mutableStateOf<List<StreamDto>>(emptyList())
    var categories by mutableStateOf<List<CategoryDto>>(emptyList())

    init {
        profiles.active()?.let { (s,u,p) -> server=s; user=u; pass=p; signedIn=true; refresh("Movies") }
    }
    fun signIn() = viewModelScope.launch {
        loading=true; error=""
        runCatching { repository.login(server.trim(), user.trim(), pass); signedIn=true; refresh("Movies") }
            .onFailure { error=it.message ?: "Login failed" }
        loading=false
    }
    fun refresh(tab:String=section) = viewModelScope.launch {
        section=tab
        if (!signedIn || tab=="Settings" || tab=="Favorites") return@launch
        loading=true; error=""
        runCatching { val result=repository.catalog(tab); categories=result.first; streams=result.second }
            .onFailure { error=it.message ?: "Unable to load content" }
        loading=false
    }
    fun streamUrl(item:StreamDto):String {
        val (s,u,p)=profiles.active() ?: return ""
        val type=when(section) { "Live TV"->"live"; "Series"->"series"; else->"movie" }
        val ext=item.extension?.takeIf { it.isNotBlank() } ?: if(type=="live") "m3u8" else "mp4"
        return "${s.trimEnd('/')}/$type/$u/$p/${item.id}.$ext"
    }
}

@Composable
private fun GeeApp(vm:GeeViewModel = hiltViewModel()) {
    if (!vm.signedIn) {
        Column(Modifier.fillMaxSize().background(Night).padding(28.dp), verticalArrangement=Arrangement.Center, horizontalAlignment=Alignment.CenterHorizontally) {
            Text("G", color=Glow, fontSize=92.sp, fontWeight=FontWeight.Black)
            Text("GEE CABLEVISION", color=Color.White, fontSize=24.sp, fontWeight=FontWeight.Bold)
            Text("Xtream Codes sign in", color=Soft)
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(vm.server,{vm.server=it},label={Text("Server URL")},singleLine=true)
            OutlinedTextField(vm.user,{vm.user=it},label={Text("Username")},singleLine=true)
            OutlinedTextField(vm.pass,{vm.pass=it},label={Text("Password")},singleLine=true)
            if(vm.error.isNotBlank()) Text(vm.error,color=Color.Red)
            Button(onClick=vm::signIn,enabled=!vm.loading,colors=ButtonDefaults.buttonColors(containerColor=Glow,contentColor=Night)) { Text(if(vm.loading) "CONNECTING…" else "SIGN IN") }
        }
    } else {
        Row(Modifier.fillMaxSize().background(Night).padding(16.dp)) {
            Column(Modifier.width(190.dp).fillMaxHeight()) {
                Text("G",color=Glow,fontSize=58.sp,fontWeight=FontWeight.Black)
                Text("GEE CABLEVISION",color=Color.White,fontWeight=FontWeight.Bold,fontSize=13.sp)
                Spacer(Modifier.height(24.dp))
                listOf("Movies","Series","Live TV","Favorites","Settings").forEach { tab ->
                    var focused by remember { mutableStateOf(false) }
                    Box(Modifier.fillMaxWidth().padding(vertical=4.dp).background(if(vm.section==tab) Color(0xFF183B39) else Card,RoundedCornerShape(10.dp))
                        .border(if(focused || vm.section==tab) 2.dp else 1.dp,if(focused || vm.section==tab) Glow else Color(0xFF283548),RoundedCornerShape(10.dp))
                        .onFocusChanged { focused=it.isFocused }.focusable().clickable { vm.refresh(tab) }.padding(14.dp)) {
                        Text(tab,color=if(vm.section==tab || focused) Glow else Color.White)
                    }
                }
            }
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(vm.section,fontSize=28.sp,fontWeight=FontWeight.Bold,color=Color.White)
                    Spacer(Modifier.weight(1f))
                    OutlinedTextField(vm.search,{vm.search=it},label={Text("Search")},singleLine=true)
                    TextButton(onClick={vm.refresh()}) { Text("Refresh") }
                }
                if(vm.error.isNotBlank()) Text(vm.error,color=Color(0xFFFF7777))
                if(vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth(),color=Glow)
                when(vm.section) {
                    "Settings" -> Text("Profile is stored in encrypted Android preferences.",color=Soft)
                    "Favorites" -> Text("Your favorites will appear here.",color=Soft)
                    else -> LazyVerticalGrid(columns=GridCells.Adaptive(150.dp),contentPadding=PaddingValues(8.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        items(vm.streams.filter { it.name.orEmpty().contains(vm.search,true) },key={it.id ?: it.name ?: it.hashCode()}) { item ->
                            Column(Modifier.background(Card,RoundedCornerShape(12.dp)).border(1.dp,Color(0xFF2B394C),RoundedCornerShape(12.dp))
                                .focusable().clickable { val url=vm.streamUrl(item); if(url.isNotBlank()) GeePlayerActivity.launch(androidx.compose.ui.platform.LocalContext.current,url,item.name.orEmpty()) }
                                .padding(8.dp)) {
                                AsyncImage(model=item.icon ?: item.cover,contentDescription=item.name,modifier=Modifier.fillMaxWidth().height(150.dp))
                                Spacer(Modifier.height(8.dp))
                                Text(item.name.orEmpty(),color=Color.White,maxLines=2,fontWeight=FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

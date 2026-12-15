package com.geecablevision.data.api

import com.geecablevision.data.db.CatalogDao
import com.geecablevision.data.db.CatalogEntity
import com.geecablevision.data.db.CategoryEntity
import com.geecablevision.security.ProfileStore
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class XtreamRepository @Inject constructor(
    private val profiles: ProfileStore,
    private val dao: CatalogDao
) {
    private var api: XtreamApi? = null
    private var base = ""
    private fun api(server: String): XtreamApi {
        val normalized = server.trimEnd('/') + "/"
        if (api == null || base != normalized) {
            base = normalized
            api = Retrofit.Builder().baseUrl(normalized)
                .client(OkHttpClient.Builder().followRedirects(true).build())
                .addConverterFactory(MoshiConverterFactory.create(Moshi.Builder().add(KotlinJsonAdapterFactory()).build()))
                .build().create(XtreamApi::class.java)
        }
        return api!!
    }

    suspend fun login(server: String, user: String, pass: String) {
        require(server.startsWith("http://") || server.startsWith("https://")) { "Enter a complete server URL including http:// or https://" }
        val response = api(server).account(user, pass)
        val auth = response.userInfo?.get("auth")?.toString()
        if (auth == "0" || auth == "false") error("The provider rejected these login details.")
        profiles.save(server, user, pass)
    }

    suspend fun catalog(kind: String): Pair<List<CategoryDto>, List<StreamDto>> {
        val (server, user, pass) = profiles.active() ?: error("Sign in to your provider first.")
        val service = api(server)
        val cats: List<CategoryDto>
        val streams: List<StreamDto>
        when (kind) {
            "Series" -> { cats = service.seriesCategories(user, pass); streams = service.seriesStreams(user, pass) }
            "Live TV" -> { cats = service.liveCategories(user, pass); streams = service.liveStreams(user, pass) }
            else -> { cats = service.movieCategories(user, pass); streams = service.movieStreams(user, pass) }
        }
        dao.clearItems(kind); dao.clearCategories(kind)
        dao.putCategories(cats.mapNotNull { c -> c.id?.let { CategoryEntity(it, kind, c.name.orEmpty()) } })
        dao.putItems(streams.mapNotNull { s -> s.id?.let { CatalogEntity(it.toString(), kind, s.name.orEmpty(), s.icon ?: s.cover, s.categoryId, s.extension, s.plot) } })
        return cats to streams
    }
}

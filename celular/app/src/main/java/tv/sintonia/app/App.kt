package tv.sintonia.app

import android.app.Application
import android.content.Context
import okhttp3.Cache
import okhttp3.OkHttpClient
import tv.sintonia.app.data.*
import java.io.File
import java.util.concurrent.TimeUnit

/** Este é o aplicativo do celular? Vale desde a montagem: no da TV, tudo o que depende disto nem entra no arquivo. */
const val PHONE = BuildConfig.PHONE
/** a mesma frase na TV, com controle remoto, e no celular, com o dedo */
fun word(tv: String, phone: String) = if (PHONE) phone else tv
/** desenho pequeno dos avisos */
val ICON = if (PHONE) R.drawable.pl_note else R.drawable.ic_launcher

open class App : Application(), coil3.SingletonImageLoader.Factory {
    /** mede a internet pelo que já está sendo baixado */
    val meter = Meter()
    /** As imagens têm uma conexão só delas, contada à parte: são a melhor medida da internet. */
    override fun newImageLoader(context: coil3.PlatformContext) = coil3.ImageLoader.Builder(context)
        .components { add(coil3.network.okhttp.OkHttpNetworkFetcherFactory({ OkHttpClient.Builder().addNetworkInterceptor(Metered(meter, true)).build() })) }.build()
    val prefs by lazy { getSharedPreferences("sintonia", Context.MODE_PRIVATE) }
    val repo by lazy { createRepo() }

    protected open fun createRepo(): Repo {
        val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
            .addNetworkInterceptor(Metered(meter, false)).addNetworkInterceptor { c ->
                // Respostas da ESPN e do TMDB podem ser reaproveitadas por algumas horas.
                val r = c.proceed(c.request())
                if (c.request().url.host in CACHED && r.isSuccessful) r.newBuilder().removeHeader("Pragma").header("Cache-Control", "public, max-age=3600").build() else r
            }
            .cache(Cache(File(cacheDir, "http"), 40L * 1024 * 1024)).build()
        return Repo(this, Db.open(this), http, prefs, KeystoreVault(), Tmdb(http, { prefs.getString("tmdb", "").orEmpty() }), Espn(http))
    }
    private companion object { val CACHED = setOf("site.api.espn.com", "api.motogp.pulselive.com", "api.themoviedb.org", "api.tvmaze.com", "api.introdb.app", "api.theintrodb.org", "v3-cinemeta.strem.io", "query.wikidata.org", "wikimedia.org", "opensubtitles-v3.strem.io") }
}

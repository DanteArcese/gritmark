package dev.gritmark.nutrition.api

import dev.gritmark.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

class FoodApiException(message: String) : IOException(message)

/**
 * Online food lookups. Only the search text or barcode leaves the phone, never the diary.
 * USDA key comes from local.properties (USDA_API_KEY); without one, USDA's shared DEMO_KEY is
 * used, which allows only a few searches per hour.
 */
@Singleton
class FoodApi @Inject constructor() {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    val usingDemoKey: Boolean get() = BuildConfig.USDA_API_KEY.isBlank()
    private val usdaKey get() = BuildConfig.USDA_API_KEY.ifBlank { "DEMO_KEY" }

    suspend fun searchUsda(query: String, pageSize: Int = 30): List<RemoteFood> =
        FoodParsers.usdaSearch(get(Request.Builder().url(searchUrl(query, pageSize)).header("X-Api-Key", usdaKey).build()))

    suspend fun usdaDetail(fdcId: String): RemoteFood? {
        val url = "$USDA/food/$fdcId".toHttpUrl()
        return FoodParsers.usdaDetail(get(Request.Builder().url(url).header("X-Api-Key", usdaKey).build()))
    }

    /** USDA Branded foods carry the UPC; used when Open Food Facts doesn't know a barcode. */
    suspend fun usdaByBarcode(code: String): RemoteFood? {
        val url = "$USDA/foods/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", code)
            .addQueryParameter("dataType", "Branded")
            .addQueryParameter("pageSize", "5")
            .build()
        val hits = FoodParsers.usdaSearch(get(Request.Builder().url(url).header("X-Api-Key", usdaKey).build()))
        return hits.firstOrNull { it.barcode != null && Barcodes.same(it.barcode, code) }
    }

    suspend fun offProduct(barcode: String): RemoteFood? {
        val url = "$OFF/api/v2/product/$barcode.json".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "code,product_name,product_name_en,brands,serving_size,serving_quantity,serving_quantity_unit,nutriments")
            .build()
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        return withContext(Dispatchers.IO) {
            call(req).use { r ->
                if (r.code == 404) return@use null // OFF answers 404 for unknown products
                if (!r.isSuccessful) throw FoodApiException("Open Food Facts error ${r.code}")
                FoodParsers.offProduct(r.body.string())
            }
        }
    }

    private suspend fun get(req: Request): String = withContext(Dispatchers.IO) {
        call(req).use { r ->
            when {
                r.code == 429 -> throw FoodApiException(
                    if (usingDemoKey) "USDA demo key limit reached. Add your own USDA_API_KEY to local.properties and rebuild." else "Too many searches; try again shortly."
                )
                r.code == 401 || r.code == 403 -> throw FoodApiException("USDA rejected the API key.")
                !r.isSuccessful -> throw FoodApiException("Food search failed (${r.code}).")
                else -> r.body.string()
            }
        }
    }

    /** Runs a request, turning low-level network errors into messages a person can act on. */
    private fun call(req: Request): okhttp3.Response = try {
        http.newCall(req).execute()
    } catch (e: java.net.UnknownHostException) {
        throw FoodApiException(
            "Can't reach ${req.url.host}. Check that you're online; if you are, a VPN, Private DNS " +
                "or ad blocker on this phone may be blocking it."
        )
    } catch (e: java.net.SocketTimeoutException) {
        throw FoodApiException("${req.url.host} didn't answer in time. Try again in a moment.")
    } catch (e: javax.net.ssl.SSLException) {
        throw FoodApiException("Secure connection to ${req.url.host} failed (${e.javaClass.simpleName}). Check the phone's date/time and network.")
    } catch (e: java.io.IOException) {
        throw FoodApiException("Network error talking to ${req.url.host}: ${e.message ?: e.javaClass.simpleName}")
    }

    companion object {
        /**
         * Generic foods (Foundation, SR Legacy) and packaged foods (Branded). "Survey (FNDDS)" is
         * left out on purpose: on 2026-11-30 any search including it failed ~50% of the time with
         * HTTP 400 from USDA, while these three succeeded every time.
         */
        private const val DATA_TYPES = "Foundation,SR%20Legacy,Branded"

        fun searchUrl(query: String, pageSize: Int = 30): okhttp3.HttpUrl = "$USDA/foods/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("pageSize", pageSize.toString())
            .addEncodedQueryParameter("dataType", DATA_TYPES)
            .build()

        const val USDA = "https://api.nal.usda.gov/fdc/v1"
        const val OFF = "https://world.openfoodfacts.org"
        const val USER_AGENT = "Gritmark/${BuildConfig.VERSION_NAME} (Android; personal food diary)"
    }
}

object Barcodes {
    /** EAN-13 "0012345678905" and UPC-A "012345678905" are the same product. */
    fun normalize(code: String) = code.trim().trimStart('0')
    fun same(a: String, b: String) = normalize(a) == normalize(b)
}

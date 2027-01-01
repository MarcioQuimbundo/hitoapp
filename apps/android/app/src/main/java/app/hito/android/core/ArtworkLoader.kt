package app.hito.android.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.hito.kit.api.HitoAPI
import app.hito.kit.copies.PhoneCopyStore
import app.hito.kit.media.ArtworkRetrieval
import app.hito.kit.media.CoverSize
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class ArtworkCache(
    baseClient: OkHttpClient = defaultClient(),
    private val phoneCopies: PhoneCopyStore? = null,
    private val disk: CoverDisk? = null,
    private val decode: (ByteArray, Int) -> Bitmap? = ::decodeSampledBitmap
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val memory = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        private var totalBytes = 0

        override fun put(key: String, value: Bitmap): Bitmap? {
            val previous = super.put(key, value)
            if (previous != null) {
                totalBytes -= previous.allocationByteCount.coerceAtLeast(1)
            }
            totalBytes += value.allocationByteCount.coerceAtLeast(1)
            trimToLimit()
            return previous
        }

        override fun remove(key: String): Bitmap? {
            val removed = super.remove(key)
            if (removed != null) {
                totalBytes -= removed.allocationByteCount.coerceAtLeast(1)
            }
            return removed
        }

        override fun clear() {
            super.clear()
            totalBytes = 0
        }

        private fun trimToLimit() {
            val iterator = entries.iterator()
            while (totalBytes > MAX_MEMORY_BYTES && iterator.hasNext()) {
                val eldest = iterator.next()
                totalBytes -= eldest.value.allocationByteCount.coerceAtLeast(1)
                iterator.remove()
            }
        }
    }
    private val memoryLock = Any()
    private val missing: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val pending = ConcurrentHashMap<String, Deferred<Bitmap?>>()
    private val client: OkHttpClient = baseClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(CookieJar.NO_COOKIES)
        .cache(disk?.cache)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var retired = false

    init {
        disk?.let { scope.launch { it.clearOtherAccounts() } }
    }

    val isRetired: Boolean
        get() = retired

    suspend fun image(request: Request, pixels: Int, offline: Boolean = false): Bitmap? {
        if (retired) return null
        val urlKey = request.url.toString()
        synchronized(memoryLock) {
            memory.get(urlKey)
        }?.let { return it }
        if (!offline && missing.contains(coverKey(request))) return null

        val existing = pending[urlKey]
        if (existing != null) {
            val bitmap = try {
                existing.await()
            } catch (_: CancellationException) {
                null
            }
            return if (retired) null else bitmap
        }

        val created = CompletableDeferred<Bitmap?>()
        val raced = pending.putIfAbsent(urlKey, created)
        if (raced != null) {
            val bitmap = try {
                raced.await()
            } catch (_: CancellationException) {
                null
            }
            return if (retired) null else bitmap
        }

        val job = scope.async {
            (if (offline) kept(request, pixels) else null) ?: fetchBitmap(request, pixels) ?: kept(request, pixels)
        }
        return try {
            val bitmap = job.await()
            created.complete(bitmap)
            pending.remove(urlKey, created)
            if (retired) return null
            if (bitmap != null) {
                synchronized(memoryLock) {
                    memory.put(urlKey, bitmap)
                }
            } else if (!offline) {
                missing.add(coverKey(request))
            }
            bitmap
        } catch (error: CancellationException) {
            job.cancel()
            created.cancel(error)
            pending.remove(urlKey, created)
            throw error
        }
    }

    fun forget(request: Request) {
        if (retired) return
        missing.remove(coverKey(request))
    }

    fun preview(request: Request): Bitmap? {
        if (retired) return null
        return synchronized(memoryLock) {
            memory[request.url.toString()] ?: CoverSize.entries.reversed().firstNotNullOfOrNull { size ->
                memory[request.url.newBuilder().query(null).addQueryParameter("size", size.value).build().toString()]
            }
        }
    }

    private fun coverKey(request: Request): String =
        request.url.newBuilder().removeAllQueryParameters("size").build().toString()

    fun retire() {
        if (retired) return
        retired = true
        for ((_, deferred) in pending) {
            deferred.cancel()
        }
        pending.clear()
        missing.clear()
        synchronized(memoryLock) {
            memory.clear()
        }
        scope.cancel()
        client.dispatcher.cancelAll()
        disk?.let { client.dispatcher.executorService.execute { it.clear() } }
    }

    private suspend fun kept(request: Request, pixels: Int): Bitmap? {
        phoneCopies?.cover(request.url.pathSegments)?.let { return decode(it, pixels) }
        if (disk == null) return null
        return fetchBitmap(request.newBuilder().cacheControl(CacheControl.FORCE_CACHE).build(), pixels)
    }

    private suspend fun fetchBitmap(request: Request, pixels: Int): Bitmap? {
        if (retired) return null
        val bytes = try {
            executeBytes(request)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return null
        } ?: return null
        return withContext(Dispatchers.Default) {
            decode(bytes, pixels)
        }
    }

    private suspend fun executeBytes(request: Request): ByteArray? =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation {
                call.cancel()
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (call.isCanceled() || continuation.isCancelled) {
                        continuation.resumeWithException(CancellationException("Artwork request cancelled", e))
                    } else {
                        continuation.resume(null)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        if (res.code != 200) {
                            continuation.resume(null)
                            return
                        }
                        val bytes = try {
                            res.body?.bytes()
                        } catch (_: IOException) {
                            null
                        }
                        continuation.resume(bytes)
                    }
                }
            })
        }

    companion object {
        private const val MAX_MEMORY_BYTES: Int = 24 * 1024 * 1024

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .cookieJar(CookieJar.NO_COOKIES)
            .cache(null)
            .build()

        internal fun decodeSampledBitmap(bytes: ByteArray, pixels: Int): Bitmap? {
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(maxOf(bounds.outWidth, bounds.outHeight), pixels)
            }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }

        internal fun sampleSize(edge: Int, pixels: Int): Int {
            var sample = 1
            while (edge / (sample * 2) >= pixels) sample *= 2
            return sample
        }
    }
}

class ArtworkRetries {
    private val semaphore = Semaphore(LIMIT)
    private val attemptedLock = Any()
    private val attempted = HashSet<ArtworkRetrieval.Subject>()

    private val _unavailable = MutableStateFlow<Set<ArtworkRetrieval.Subject>>(emptySet())
    val unavailable: StateFlow<Set<ArtworkRetrieval.Subject>> = _unavailable.asStateFlow()

    private val _revisions = MutableStateFlow<Map<ArtworkRetrieval.Subject, Int>>(emptyMap())
    val revisions: StateFlow<Map<ArtworkRetrieval.Subject, Int>> = _revisions.asStateFlow()

    suspend fun fetched(subject: ArtworkRetrieval.Subject, api: HitoAPI): Boolean {
        val inserted = synchronized(attemptedLock) {
            attempted.add(subject)
        }
        if (!inserted) return false
        return semaphore.withPermit {
            try {
                when (ArtworkRetrieval(api).retrieve(subject)) {
                    ArtworkRetrieval.Outcome.READY -> true
                    ArtworkRetrieval.Outcome.UNAVAILABLE -> {
                        _unavailable.update { it + subject }
                        false
                    }
                    ArtworkRetrieval.Outcome.FAILED -> false
                    ArtworkRetrieval.Outcome.CANCELLED -> {
                        synchronized(attemptedLock) {
                            attempted.remove(subject)
                        }
                        false
                    }
                }
            } catch (error: CancellationException) {
                synchronized(attemptedLock) {
                    attempted.remove(subject)
                }
                throw error
            } catch (_: Exception) {
                false
            }
        }
    }

    fun retry(subject: ArtworkRetrieval.Subject) {
        _unavailable.update { it - subject }
        synchronized(attemptedLock) {
            attempted.remove(subject)
        }
        _revisions.update { current ->
            current + (subject to ((current[subject] ?: 0) + 1))
        }
    }

    fun isMissing(path: List<String>): Boolean {
        val subject = ArtworkRetrieval.Subject.fromPath(path) ?: return false
        return _unavailable.value.contains(subject)
    }

    fun retry(path: List<String>) {
        val subject = ArtworkRetrieval.Subject.fromPath(path) ?: return
        retry(subject)
    }

    companion object {
        const val LIMIT: Int = 4
    }
}

class ArtworkLoader(
    context: Context,
    private val apiProvider: () -> HitoAPI?
) {
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(CookieJar.NO_COOKIES)
        .cache(null)
        .addInterceptor { chain ->
            val original = chain.request()
            val api = apiProvider()
            val builder = original.newBuilder()
                .cacheControl(CacheControl.FORCE_NETWORK)
            if (api != null && api.address.isSameServer(original.url)) {
                for ((key, value) in api.authorization) {
                    builder.header(key, value)
                }
            }
            chain.proceed(builder.build())
        }
        .build()

    val imageLoader: ImageLoader = ImageLoader.Builder(context.applicationContext)
        .diskCachePolicy(CachePolicy.DISABLED)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
        }
        .build()
}

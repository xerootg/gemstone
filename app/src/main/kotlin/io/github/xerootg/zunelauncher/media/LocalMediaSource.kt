package io.github.xerootg.zunelauncher.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import io.github.xerootg.zunelauncher.data.StoredFiles

/** Music and video files on the phone, read through MediaStore. */
class LocalMediaSource(private val context: Context) : MediaSource {
    override val name = "local"

    override val shelves = setOf(Shelf.Music, Shelf.Clips)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loadLock = Mutex()

    // Guards the revision bump with the clear, and the revision check with the store, so a
    // load can never keep a copy that a change has already made stale.
    private val cacheLock = Any()

    @Volatile
    private var library: LocalLibrary? = null

    // The phone's videos in name order, read once per change like the music.
    @Volatile
    private var videoList: List<Video>? = null
    private var pendingChange: Job? = null

    private val _access = MutableStateFlow(SourceAccess(audio = false, video = false))
    override val access: StateFlow<SourceAccess> = _access

    private val _revision = MutableStateFlow(0)
    override val revision: StateFlow<Int> = _revision

    // Kept apart from the other settings so the backup rules can leave them on the phone.
    private val localRatings = LocalRatings(PreferenceRatingFile(context.getSharedPreferences(StoredFiles.RATINGS, Context.MODE_PRIVATE)))

    /** What the music screens ask for when [access] has no audio; video is asked for on its own. */
    val audioPermission: String = AUDIO_PERMISSION

    /**
     * What the video screens ask for. From Android 14 this includes the "only the videos I
     * pick" grant, so the system offers that choice and this app keeps what was picked instead
     * of losing it each time it goes to the background.
     */
    val videoPermissions: List<String> = VIDEO_PERMISSIONS

    init {
        // Watching needs no permission, and registering once means a later grant just works.
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = changed()
        }
        for (uri in listOf(AUDIO_URI, VIDEO_URI)) {
            try {
                context.contentResolver.registerContentObserver(uri, true, observer)
            } catch (e: Exception) {
                Log.w(TAG, "cannot watch $uri", e)
            }
        }
        refresh()
    }

    /**
     * Re-checks permission; call after a permission answer and when the app comes back. With
     * [force] the content is read again even when access looks the same: picking a different
     * few videos leaves the permissions as they were but changes what can be read.
     */
    fun refresh(force: Boolean = false) {
        val video = granted(VIDEO_PERMISSION)
        val picked = SELECTED_PERMISSION?.let(::granted) == true
        val now = SourceAccess(audio = granted(AUDIO_PERMISSION), video = video || picked, videoLimited = !video && picked)
        if (now == _access.value && !force) return
        // Only the music is parsed into a library; a video answer leaves it as it was.
        val keepMusic = now.audio == _access.value.audio
        _access.value = now
        invalidate(keepMusic)
    }

    // A scan or a copy arrives as a burst of change calls; wait for it to finish.
    private fun changed() {
        pendingChange?.cancel()
        pendingChange = scope.launch {
            delay(CHANGE_SETTLE_MS)
            invalidate()
        }
    }

    /**
     * Tells readers to ask again. Called from the main thread and from IO. [keepMusic] keeps
     * the parsed music library when only video changed, so that asking again is cheap.
     */
    private fun invalidate(keepMusic: Boolean = false) {
        synchronized(cacheLock) {
            // Clear first: a reader woken by the new revision must not find the old copy.
            if (!keepMusic) library = null
            videoList = null
            _revision.value += 1
        }
    }

    // The first answer of each kind builds its index over the whole library: keep that off main.
    override suspend fun artists() = withContext(Dispatchers.Default) { library().artists() }

    override suspend fun albums(within: MediaId, limit: Int) = withContext(Dispatchers.Default) { library().albums(within).take(limit) }

    // The phone's library is read whole anyway; a page is a slice of it.
    override suspend fun albumPage(from: Int, count: Int) =
        withContext(Dispatchers.Default) { LocalLibrary.pageOf(library().albums(null), from, count) }

    override suspend fun tracks(within: MediaId) = withContext(Dispatchers.Default) { library().tracks(within) }

    override suspend fun trackPage(from: Int, count: Int) =
        withContext(Dispatchers.Default) { LocalLibrary.pageOf(library().tracks(null), from, count) }

    override suspend fun genres() = withContext(Dispatchers.Default) { library().genres() }

    // A page is a slice of the whole list, which is read once and kept until something changes.
    override suspend fun videoPage(shelf: Shelf, from: Int, count: Int): List<Video> =
        if (shelf == Shelf.Clips) LocalLibrary.pageOf(videos(), from, count) else emptyList()

    override suspend fun video(id: MediaId): Video? =
        if (id.source == name && id.kind == MediaId.Kind.Video) videos().find { it.id == id } else null

    private suspend fun videos(): List<Video> {
        videoList?.let { return it }
        val seen = _revision.value
        val read = readVideos()
        // As for the music: a change that landed mid-read makes this copy stale.
        synchronized(cacheLock) { if (_revision.value == seen) videoList = read }
        return read
    }

    private suspend fun readVideos(): List<Video> = withContext(Dispatchers.IO) {
        if (!_access.value.video) return@withContext emptyList()
        val found = ArrayList<Video>()
        query(
            VIDEO_URI,
            arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.TITLE, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DURATION),
            null,
        ) { cursor ->
            val id = cursor.getLong(0)
            val title = LocalLibrary.clean(cursor.getString(1))
                ?: LocalLibrary.clean(cursor.getString(2))?.substringBeforeLast('.')
                ?: LocalLibrary.UNKNOWN
            val uri = ContentUris.withAppendedId(VIDEO_URI, id).toString()
            // A video's own URI is its artwork: screens ask the resolver for a thumbnail of it.
            found += Video(MediaId(name, MediaId.Kind.Video, id.toString()), title, cursor.getLong(3).coerceAtLeast(0), uri, uri)
        }
        found.sortedBy { LocalLibrary.sortKey(it.title) }
    }

    // Any song, not only the phone's own: the library keeps here, by id, the ratings of songs
    // whose own source keeps none (see CombinedSource).
    override fun unratable(id: MediaId) = if (id.kind != MediaId.Kind.Track) Unratable.NotASong else null

    override val ratings: StateFlow<Ratings> = localRatings.ratings

    override suspend fun rate(id: MediaId, rating: Rating): SourceTrouble? {
        // The phone's own storage failing is the nearest thing here to a server error.
        return if (localRatings.rate(id, rating)) null else SourceTrouble.Failed
    }

    /** The ratings kept on the phone of songs from [source], by key: for offering them to that source once it keeps its own. */
    suspend fun phoneRatings(source: String): Map<String, Rating> = localRatings.rated(source)

    // The file only changes through this app, so once read it never needs reading again.
    override fun loadRatings(again: Boolean) {
        scope.launch { localRatings.load() }
    }

    private suspend fun library(): LocalLibrary {
        library?.let { return it }
        return loadLock.withLock {
            library ?: run {
                val seen = _revision.value
                val loaded = withContext(Dispatchers.IO) { load() }
                // A change that landed mid-load makes this copy stale: hand it out, do not keep it.
                synchronized(cacheLock) { if (_revision.value == seen) library = loaded }
                loaded
            }
        }
    }

    private fun load(): LocalLibrary {
        val rows = ArrayList<AudioRow>()
        if (_access.value.audio) {
            // Before API 30 the genre is not a column on the track; it comes from a side table.
            val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            val sideGenres = if (modern) emptyMap() else genresBeforeR()
            val columns = mutableListOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ARTIST_ID,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.YEAR,
                MediaStore.Audio.Media.TRACK,
                MediaStore.Audio.Media.DURATION,
            )
            if (modern) {
                columns += listOf(MediaStore.Audio.Media.ALBUM_ARTIST, MediaStore.Audio.Media.GENRE_ID, MediaStore.Audio.Media.GENRE)
            }
            // Ringtones, alarms and voice notes are audio too, but not music.
            query(AUDIO_URI, columns.toTypedArray(), "${MediaStore.Audio.Media.IS_MUSIC} != 0") { cursor ->
                val id = cursor.getLong(0)
                val side = sideGenres[id]
                rows += AudioRow(
                    id = id,
                    title = cursor.getString(1),
                    fileName = cursor.getString(2),
                    artist = cursor.getString(3),
                    artistId = cursor.getLong(4),
                    album = cursor.getString(5),
                    albumId = cursor.getLong(6),
                    albumArtist = if (modern) cursor.getString(10) else null,
                    year = cursor.getInt(7),
                    track = cursor.getInt(8),
                    durationMs = cursor.getLong(9),
                    genreId = if (modern) (if (cursor.isNull(11)) null else cursor.getLong(11)) else side?.first,
                    genre = if (modern) cursor.getString(12) else side?.second,
                )
            }
        }
        return LocalLibrary(
            source = name,
            rows = rows,
            trackUri = { ContentUris.withAppendedId(AUDIO_URI, it).toString() },
            albumArt = { ContentUris.withAppendedId(ALBUM_ART_URI, it).toString() },
        )
    }

    /** Track id to its genre, for API 28 and 29. A track in several genres keeps the first. */
    private fun genresBeforeR(): Map<Long, Pair<Long, String>> {
        val genres = ArrayList<Pair<Long, String>>()
        @Suppress("DEPRECATION")
        query(MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME), null) {
            it.getString(1)?.let { name -> genres += it.getLong(0) to name }
        }
        val byTrack = HashMap<Long, Pair<Long, String>>()
        for (genre in genres) {
            @Suppress("DEPRECATION")
            query(MediaStore.Audio.Genres.Members.getContentUri("external", genre.first), arrayOf(MediaStore.Audio.Genres.Members.AUDIO_ID), null) {
                byTrack.putIfAbsent(it.getLong(0), genre)
            }
        }
        return byTrack
    }

    private fun query(uri: Uri, columns: Array<String>, selection: String?, row: (Cursor) -> Unit) {
        try {
            context.contentResolver.query(uri, columns, selection, null, null)?.use { cursor ->
                while (cursor.moveToNext()) row(cursor)
            }
        } catch (e: Exception) {
            // Permission revoked between the check and the query, or a provider quirk: an
            // empty list is the honest answer, and access reports the rest.
            Log.w(TAG, "query failed for $uri", e)
        }
    }

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val TAG = "LocalMediaSource"
        const val CHANGE_SETTLE_MS = 500L
        val AUDIO_URI: Uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val VIDEO_URI: Uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val ALBUM_ART_URI: Uri = Uri.parse("content://media/external/audio/albumart")

        val AUDIO_PERMISSION =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE
        val VIDEO_PERMISSION =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_VIDEO
            else Manifest.permission.READ_EXTERNAL_STORAGE
        val SELECTED_PERMISSION =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            else null
        val VIDEO_PERMISSIONS = listOfNotNull(VIDEO_PERMISSION, SELECTED_PERMISSION)
    }
}

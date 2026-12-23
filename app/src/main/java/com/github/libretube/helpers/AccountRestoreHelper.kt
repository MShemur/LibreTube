package com.github.libretube.helpers

import android.content.Context
import android.util.Log
import android.widget.Toast
import com.github.libretube.R
import com.github.libretube.api.MediaServiceRepository
import com.github.libretube.api.obj.WatchHistoryEntry
import com.github.libretube.api.obj.WatchHistoryEntryMetadata
import com.github.libretube.constants.PreferenceKeys
import com.github.libretube.db.DatabaseHelper
import com.github.libretube.enums.SyncServerType
import com.github.libretube.enums.WatchHistoryStatus
import com.github.libretube.extensions.TAG
import com.github.libretube.extensions.parallelMap
import com.github.libretube.extensions.toID
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.obj.BackupFile
import com.github.libretube.repo.UserDataRepository
import com.github.libretube.repo.UserDataRepositoryHelper
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException

private typealias Attempt = suspend (String, suspend () -> Unit) -> Unit

/**
 * fork: restoring a backup while logged in to a sync server (LibreTube sync or Piped).
 *
 * The plain restore wipes the preferences, which also wiped the chosen sync server, so the
 * user looked logged out. It also wrote subscriptions and playlists only to the local
 * database, which is not shown while an account is in use. Here the account settings are kept
 * and the backup content is added to the account (without duplicates).
 */
object AccountRestoreHelper {
    /** preferences that belong to the account login and survive a restore while logged in */
    val ACCOUNT_KEYS = setOf(
        PreferenceKeys.SYNC_SERVER_TYPE,
        PreferenceKeys.LIBRETUBE_SYNC_SERVER_URL,
        PreferenceKeys.AUTH_INSTANCE
    )

    private const val PLAYLIST_CHUNK = 50
    private const val PARALLEL_CALLS = 5
    private const val HISTORY_PAGE = 100

    fun isLoggedIn(): Boolean =
        UserDataRepositoryHelper.syncServerType != SyncServerType.NONE &&
            PreferenceHelper.getToken().isNotBlank()

    /**
     * Add the subscriptions, playlists, bookmarks, channel groups and watch history of [backup]
     * to the account. Piped keeps bookmarks, groups and history on the device, which the plain
     * restore already filled, so these go to the server only for the LibreTube sync server.
     */
    suspend fun pushToAccount(context: Context, backup: BackupFile) {
        @Suppress("DEPRECATION")
        val repo = UserDataRepositoryHelper.userDataRepository
        val toServer = UserDataRepositoryHelper.syncServerType == SyncServerType.LIBRETUBE
        val failed = AtomicInteger()

        val attempt: Attempt = { what, block ->
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG(), "account restore, $what: $e")
                failed.incrementAndGet()
            }
        }

        context.toastFromMainDispatcher(R.string.restore_to_account_started, Toast.LENGTH_LONG)

        attempt("subscriptions") { pushSubscriptions(repo, backup, attempt) }
        attempt("playlists") { pushPlaylists(repo, backup, attempt) }
        if (toServer) {
            attempt("bookmarks") { pushBookmarks(repo, backup, attempt) }
            attempt("groups") { pushGroups(repo, backup, attempt) }
            attempt("history") { pushHistory(repo, backup, attempt) }
        }

        val errors = failed.get()
        if (errors == 0) {
            context.toastFromMainDispatcher(R.string.restore_to_account_done, Toast.LENGTH_LONG)
        } else {
            context.toastFromMainDispatcher(
                context.getString(R.string.restore_to_account_errors, errors),
                Toast.LENGTH_LONG
            )
        }
    }

    private suspend fun pushSubscriptions(repo: UserDataRepository, backup: BackupFile, attempt: Attempt) {
        val subs = backup.subscriptions.orEmpty()
        if (subs.isEmpty()) return
        val existing = repo.getSubscriptionChannelIds().toSet()
        val (named, unnamed) = subs
            .filter { it.channelId.isNotBlank() && it.channelId !in existing }
            .distinctBy { it.channelId }
            .partition { !it.name.isNullOrBlank() }

        named.chunked(PARALLEL_CALLS).forEach { chunk ->
            chunk.parallelMap { s ->
                attempt("subscribe ${s.channelId}") {
                    repo.subscribe(s.channelId, s.name.orEmpty(), s.avatar, s.verified)
                }
            }
        }
        // no name in the backup: the channel info has to be fetched first
        if (unnamed.isNotEmpty()) {
            attempt("import subscriptions") { repo.importSubscriptions(unnamed.map { it.channelId }) }
        }
    }

    private suspend fun pushPlaylists(repo: UserDataRepository, backup: BackupFile, attempt: Attempt) {
        val local = backup.localPlaylists.orEmpty()
        val piped = backup.playlists.orEmpty()
        if (local.isEmpty() && piped.isEmpty()) return

        val byName = repo.getPlaylists().filter { it.id != null }
            .associate { it.name.orEmpty() to it.id!! }.toMutableMap()

        if (local.isEmpty()) {
            // a Piped-format backup has only video links: fetch the videos while importing
            val missing = piped.filter { !it.name.isNullOrBlank() && it.name !in byName }
            if (missing.isNotEmpty()) attempt("import playlists") { repo.importPlaylists(missing) }
            return
        }

        for ((playlist, videos) in local) {
            attempt("playlist ${playlist.name}") {
                val existingId = byName[playlist.name]
                val playlistId = existingId
                    ?: repo.createPlaylist(playlist.name)?.also { byName[playlist.name] = it }
                    ?: throw Exception("could not create the playlist")
                val present = if (existingId != null) playlistVideoIds(repo, existingId) else emptySet()
                val items = videos
                    .filter { it.videoId.isNotBlank() && it.videoId !in present }
                    .distinctBy { it.videoId }
                    .map { it.toStreamItem().copy(uploaderUrl = it.uploaderUrl.orEmpty()) }
                // a video without uploader may be refused: add those one by one,
                // so that they do not take the rest of a chunk with them
                val (full, partial) = items.partition { !it.uploaderUrl.isNullOrBlank() }
                (full.chunked(PLAYLIST_CHUNK) + partial.map { listOf(it) }).forEach { chunk ->
                    attempt("add to ${playlist.name}") { repo.addToPlaylist(playlistId, *chunk.toTypedArray()) }
                }
            }
        }
    }

    /** ids of all videos of an account playlist, following the pages like clonePlaylist does */
    private suspend fun playlistVideoIds(repo: UserDataRepository, playlistId: String): Set<String> {
        val first = repo.getPlaylist(playlistId)
        val ids = first.relatedStreams.mapNotNull { it.url?.toID() }.toMutableSet()
        var nextPage = first.nextpage
        while (nextPage != null) {
            nextPage = runCatching {
                MediaServiceRepository.instance.getPlaylistNextPage(playlistId, nextPage!!).also { page ->
                    page.relatedStreams.mapNotNullTo(ids) { it.url?.toID() }
                }.nextpage
            }.getOrNull()
        }
        return ids
    }

    private suspend fun pushBookmarks(repo: UserDataRepository, backup: BackupFile, attempt: Attempt) {
        val bookmarks = backup.playlistBookmarks.orEmpty()
        if (bookmarks.isEmpty()) return
        val existing = repo.getPlaylistBookmarks().map { it.playlistId }.toSet()
        bookmarks.filter { it.playlistId.isNotBlank() && it.playlistId !in existing }
            .distinctBy { it.playlistId }
            .forEach { attempt("bookmark ${it.playlistId}") { repo.createPlaylistBookmark(it) } }
    }

    private suspend fun pushGroups(repo: UserDataRepository, backup: BackupFile, attempt: Attempt) {
        val groups = backup.groups.orEmpty()
        if (groups.isEmpty()) return
        val existing = repo.getSubscriptionGroups().associateBy { it.name }
        for (group in groups) {
            attempt("group ${group.name}") {
                val old = existing[group.name]
                val groupId = old?.id ?: repo.createSubscriptionGroup(group.name)
                val present = old?.channels.orEmpty().toSet()
                group.channels.distinct().filter { it !in present }.forEach { channelId ->
                    attempt("group ${group.name} + $channelId") {
                        repo.addToSubscriptionGroup(groupId, channelId)
                    }
                }
            }
        }
    }

    private suspend fun pushHistory(repo: UserDataRepository, backup: BackupFile, attempt: Attempt) {
        val history = backup.watchHistory.orEmpty().filter { it.videoId.isNotBlank() }.distinctBy { it.videoId }
        if (history.isEmpty()) return

        val present = mutableSetOf<String>()
        var cursor: Any? = null
        do {
            val (page, next) = repo.getWatchHistory(HISTORY_PAGE, cursor, WatchHistoryStatus.ALL)
            page.forEach { present.add(it.metadata.videoId) }
            cursor = next
        } while (cursor != null && page.isNotEmpty())

        val positions = backup.watchPositions.orEmpty().associate { it.videoId to it.position }
        val now = System.currentTimeMillis()
        // the backup keeps the order, not the dates: the last entry is the newest
        val entries = history.mapIndexedNotNull { index, item ->
            if (item.videoId in present) return@mapIndexedNotNull null
            val position = positions[item.videoId]
            val finished = position != null && DatabaseHelper.isVideoWatched(position, item.duration)
            WatchHistoryEntry(
                metadata = WatchHistoryEntryMetadata(
                    videoId = item.videoId,
                    addedDate = now - (history.size - index) * 1000L,
                    finished = finished,
                    positionMillis = position
                ),
                video = item.toStreamItem().copy(uploaderUrl = item.uploaderUrl.orEmpty())
            )
        }
        entries.chunked(PARALLEL_CALLS).forEach { chunk ->
            chunk.parallelMap { entry ->
                attempt("history ${entry.metadata.videoId}") { repo.addToWatchHistory(entry) }
            }
        }
    }
}

package dev.angel.sonora.ui

import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.actions.MenuAction
import dev.angel.sonora.core.ui.actions.TrackActions

/**
 * Lo que cualquier pantalla puede pedir sobre una canción: lo hace [viewModel] y, si hace falta preguntar algo, se abre
 * una hoja de [sheets].
 */
@Suppress("TooManyFunctions") // Una por acción de TrackActions.
internal class AppTrackActions(private val viewModel: TrackActionsViewModel, private val sheets: AppSheets, private val links: AppLinks) :
    TrackActions {
    override fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean, from: String?) =
        viewModel.play(tracks, startIndex, shuffle, from = from)

    override fun playRecommended(tracks: List<Track>, startIndex: Int, from: String?) =
        viewModel.play(tracks, startIndex, shuffle = false, PlayOrigin.RECOMMENDATION, from)

    override fun startRadio(track: Track) = viewModel.startRadio(track)

    override fun startArtistRadio(name: String) = viewModel.startArtistRadio(name)

    override fun listenOnline() = viewModel.listenOnline()

    override fun openArtist(name: String) = links.onlineArtist(name)

    override fun playAsRadio(track: Track, from: String?) = viewModel.playAsRadio(track, from)

    override fun playNext(tracks: List<Track>) = viewModel.playNext(tracks)
    override fun addToQueue(tracks: List<Track>) = viewModel.addToQueue(tracks)
    override fun toggleLike(track: Track) = viewModel.toggleLike(track)

    override fun saveToPlaylist(tracks: List<Track>) {
        sheets.save = tracks
    }

    override fun openMenu(track: Track, extraActions: List<MenuAction>) {
        sheets.menu = MenuRequest(track, extraActions)
    }

    override fun playRemote(tracks: List<RemoteTrack>, startIndex: Int, from: String?) = viewModel.playRemote(tracks, startIndex, from)

    override fun playRemoteAsRadio(track: RemoteTrack) = viewModel.withSavedTrack(track) { saved -> viewModel.playAsRadio(saved, null) }

    override fun openRemoteMenu(track: RemoteTrack) = viewModel.withSavedTrack(track) { saved ->
        sheets.menu = MenuRequest(saved, emptyList())
    }

    override fun download(tracks: List<Track>) = viewModel.download(tracks)
    override fun removeDownload(track: Track) = viewModel.removeDownload(track)
    override fun downloadOption(track: RemoteTrack, format: StreamCandidate) = viewModel.downloadOption(track, format)

    override fun downloadMix(tracks: List<Track>?) = viewModel.downloadMix(tracks)

    override fun deleteFromDevice(tracks: List<Track>) {
        sheets.delete = tracks.filter { !it.isRemote }.takeIf { it.isNotEmpty() }
    }
}

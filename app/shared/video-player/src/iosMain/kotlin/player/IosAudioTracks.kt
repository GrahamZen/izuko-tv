/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.player

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.player.tracks.AttachedAudioTracks
import me.him188.ani.app.domain.player.tracks.PlayerTrackChooser
import me.him188.ani.app.domain.player.tracks.TrackCandidate
import me.him188.ani.app.domain.player.tracks.TrackChoicePolicy
import me.him188.ani.app.domain.player.tracks.TrackLanguage
import me.him188.ani.app.domain.player.tracks.TrackPick
import me.him188.ani.utils.coroutines.childScope
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.openani.mediamp.InternalForInheritanceMediampApi
import org.openani.mediamp.InternalMediampApi
import org.openani.mediamp.avkit.AVKitMediampPlayer
import org.openani.mediamp.metadata.AudioTrack
import org.openani.mediamp.metadata.TrackLabel
import platform.AVFoundation.AVMediaCharacteristicAudible
import platform.AVFoundation.AVMediaSelectionGroup
import platform.AVFoundation.AVMediaSelectionOption
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMutableAudioMix
import platform.AVFoundation.AVMutableAudioMixInputParameters
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerItemTrack
import platform.AVFoundation.AVPlayerTimeControlStatusPlaying
import platform.AVFoundation.asset
import platform.AVFoundation.audioMix
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentMediaSelection
import platform.AVFoundation.extendedLanguageTag
import platform.AVFoundation.languageCode
import platform.AVFoundation.mediaType
import platform.AVFoundation.mediaSelectionGroupForMediaCharacteristic
import platform.AVFoundation.selectMediaOption
import platform.AVFoundation.timeControlStatus
import platform.AVFoundation.tracks
import platform.CoreMedia.kCMTimeZero
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.localizedStringForLanguageCode
import kotlin.coroutines.CoroutineContext

/**
 * iOS 上的音轨: mediamp 的 AVKit 后端没有轨道功能, 这里直接管 AVPlayerItem, 接到与安卓同一套选择 ([PlayerTrackChooser], 默认日语、记住用户选过的)
 * 与同一个「音轨」按钮上 (见 [AttachedAudioTracks]).
 *
 * 多条音轨在文件里有两种写法:
 * - 写成二选一 (mp4 里同一个 alternate group, HLS 的多个音频): AVPlayer 只放一条, 用媒体选项 (AVMediaSelectionGroup) 切;
 * - 各自独立又都启用 (有的压制工具给每条单独一个 alternate group): AVPlayer 把几条**一起放出来**, 两种语言叠着响.
 *   这种一打开就只留选中的那条, 其余停用并把音量归零, 切换也是换着来 (见 [playOnly]).
 *
 * 只在主线程上用.
 */
@OptIn(InternalForInheritanceMediampApi::class, InternalMediampApi::class, ExperimentalForeignApi::class)
internal class IosAudioTracks private constructor(
    private val player: AVKitMediampPlayer,
    scope: CoroutineScope,
) : AttachedAudioTracks.Tracks {
    override val selected = MutableStateFlow<AudioTrack?>(null)
    override val candidates = MutableStateFlow<List<AudioTrack>>(emptyList())
    override var trackChooser: PlayerTrackChooser? = null

    /** @property itemTrack 独立的一条, 靠启用停用切; [option] 二选一里的一项 */
    private class Entry(val track: AudioTrack, val candidate: TrackCandidate, val itemTrack: AVPlayerItemTrack?, val option: AVMediaSelectionOption?)

    private var item: AVPlayerItem? = null
    private var group: AVMediaSelectionGroup? = null
    private var entries: List<Entry> = emptyList()

    /** 开始放以后要不要把选中的那条再设一遍 (见 [playOnly]) */
    private var repeatOncePlaying = false

    init {
        scope.launch(Dispatchers.Main) {
            player.mediaData.collectLatest { data ->
                if (data == null) return@collectLatest clear()
                // 换资源、原地重开都会换 item; 就绪之后才读得到轨道
                while (true) {
                    val current = player.impl.currentItem
                    if (current != item && current?.status == AVPlayerItemStatusReadyToPlay) open(current)
                    if (repeatOncePlaying && player.impl.timeControlStatus == AVPlayerTimeControlStatusPlaying) {
                        repeatOncePlaying = false
                        entries.firstOrNull { it.track == selected.value }?.let(::playOnly)
                        logger.info { "Audio tracks once playing: ${entries.map { "${it.candidate.id} ${if (it.itemTrack?.enabled == true) "on" else "off"}" }}" }
                    }
                    delay(if (current == item && !repeatOncePlaying) IDLE_POLL_MILLIS else OPENING_POLL_MILLIS)
                }
            }
        }
    }

    private fun clear() {
        item = null
        group = null
        entries = emptyList()
        repeatOncePlaying = false
        candidates.value = emptyList()
        selected.value = null
    }

    private fun open(current: AVPlayerItem) {
        clear()
        item = current
        val audio = current.tracks.filterIsInstance<AVPlayerItemTrack>().filter { it.assetTrack?.mediaType == AVMediaTypeAudio }
        if (audio.count { it.enabled } > 1) {
            entries = audio.mapIndexed { index, track ->
                val asset = track.assetTrack
                entry(index, "track-${asset?.trackID}", asset?.extendedLanguageTag ?: asset?.languageCode, name = null, itemTrack = track)
            }
        } else {
            val options = current.asset.mediaSelectionGroupForMediaCharacteristic(AVMediaCharacteristicAudible)
            group = options
            entries = options?.options.orEmpty().filterIsInstance<AVMediaSelectionOption>().mapIndexed { index, option ->
                entry(index, "option-$index", option.extendedLanguageTag, option.displayName, option = option)
            }
        }
        if (entries.size < 2) {
            entries = emptyList()
            return
        }
        candidates.value = entries.map { it.track }
        val picked = automatic()
        logger.info { "Audio tracks of new media: ${entries.map { it.candidate }}, ${if (group == null) "all enabled at once" else "alternatives"} -> ${picked.candidate}" }
        apply(picked)
        repeatOncePlaying = group == null
    }

    /** 不看用户这一次点了什么时该放哪条: 这部番记下的、日语、容器默认的 (见 [TrackChoicePolicy]), 都没有时第一条. */
    private fun automatic(): Entry {
        val all = entries.map { it.candidate }
        val pick = trackChooser?.chooseAudio(all) ?: TrackChoicePolicy.pickAudio(all, remembered = null)
        (pick as? TrackPick.Select)?.let { p -> entries.firstOrNull { it.candidate.id == p.id } }?.let { return it }
        val playing = group?.let { item?.currentMediaSelection?.selectedMediaOptionInMediaSelectionGroup(it) }
        return entries.firstOrNull { it.option != null && it.option == playing } ?: entries.first()
    }

    override fun select(track: AudioTrack?): Boolean {
        if (entries.isEmpty()) return false
        val target = if (track == null) null else entries.firstOrNull { it.track.id == track.id } ?: return false
        logger.info { "Audio switched by user: ${target?.candidate}" }
        trackChooser?.onManualAudio(target?.candidate)
        apply(target ?: automatic())
        return true
    }

    private fun apply(target: Entry) {
        val options = group
        if (options != null) {
            item?.selectMediaOption(target.option, options)
        } else {
            playOnly(target)
        }
        selected.value = target.track
    }

    /**
     * 各自独立的几条里只放 [target]: 别的停用, 音量也归零. 只停用不够: 还没开始放就停用的那条照样会响 (iPhone 上读它的状态是停用,
     * 放着的时候换一次才真停), 音量在混音那一步归零, 不看它停没停. 开始放以后再设一遍 ([repeatOncePlaying]).
     */
    private fun playOnly(target: Entry) {
        // 先开要放的再停别的, 中间不断声
        target.itemTrack?.enabled = true
        entries.forEach { if (it !== target) it.itemTrack?.enabled = false }
        val volumes = entries.mapNotNull { entry ->
            entry.itemTrack?.assetTrack?.let { asset ->
                AVMutableAudioMixInputParameters.audioMixInputParametersWithTrack(asset)
                    .apply { setVolume(if (entry === target) 1f else 0f, atTime = kCMTimeZero.readValue()) }
            }
        }
        item?.audioMix = AVMutableAudioMix.audioMix().apply { setInputParameters(volumes) }
    }

    private fun entry(
        index: Int,
        id: String,
        language: String?,
        name: String?,
        itemTrack: AVPlayerItemTrack? = null,
        option: AVMediaSelectionOption? = null,
    ): Entry {
        val code = language?.takeIf { it.isNotBlank() && it != "und" }
        val shown = name?.takeIf { it.isNotBlank() } ?: code?.let { NSLocale.currentLocale.localizedStringForLanguageCode(it) ?: it }
        return Entry(
            // 认不出语言的不起名: 界面上写「音轨 N」
            AudioTrack(id, "${index + 1}", shown, listOfNotNull(shown?.let { TrackLabel(null, it) })),
            TrackCandidate(id, name, TrackLanguage.of(name, code)),
            itemTrack,
            option,
        )
    }

    companion object {
        private val logger = logger<IosAudioTracks>()
        private const val OPENING_POLL_MILLIS = 50L
        private const val IDLE_POLL_MILLIS = 1000L

        fun attachTo(player: AVKitMediampPlayer, parentCoroutineContext: CoroutineContext) {
            val scope = parentCoroutineContext.childScope()
            AttachedAudioTracks.attach(player, IosAudioTracks(player, scope))
            scope.coroutineContext.job.invokeOnCompletion { AttachedAudioTracks.detach(player) }
        }
    }
}

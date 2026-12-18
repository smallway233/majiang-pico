package com.example.mahjongtable.p4f2c9a17.content

import android.content.Context
import android.net.Uri
import com.pico.spatial.core.ecs.resource.AudioResource
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** 音效种类。 */
enum class SoundKind { DISCARD, CLAIM, WIN }

/**
 * 运行时合成并加载音效。
 *
 * 项目没有随包音频素材，这里用代码生成标准 16-bit PCM WAV 写入 `filesDir`，
 * 再用 `AudioResource.load(name, uri, context)` 从 `file://` 加载（官方支持该 scheme）。
 *
 * 三种音色：
 * - DISCARD：880Hz 短促"啪"（出牌）
 * - CLAIM：上行双音（鸣牌）
 * - WIN：上行三音琶音（胡牌）
 */
class Sounds(context: Context) {
    private val resources = mutableMapOf<SoundKind, AudioResource>()

    init {
        val dir = File(context.cacheDir, "sfx").apply { mkdirs() }
        val specs = mapOf(
            SoundKind.DISCARD to doubleTone(f1 = 880f, f2 = 0f, durationSec = 0.07, volume = 0.55),
            SoundKind.CLAIM to doubleTone(f1 = 660f, f2 = 990f, durationSec = 0.16, volume = 0.55),
            SoundKind.WIN to doubleTone(f1 = 784f, f2 = 1175f, durationSec = 0.42, volume = 0.6),
        )
        specs.forEach { (kind, samples) ->
            val file = File(dir, "${kind.name.lowercase()}.wav")
            writeWav(file, samples)
            resources[kind] = AudioResource.load(kind.name, Uri.fromFile(file), context)
        }
    }

    /** 取出某类音效；加载失败返回 null（调用方静默跳过，不影响牌局）。 */
    fun resource(kind: SoundKind): AudioResource? = resources[kind]

    /** 释放全部音频资源（场景销毁时调用）。 */
    fun release() {
        resources.values.forEach {
            runCatching { it.close() }
        }
        resources.clear()
    }

    /** 生成"先短音、可选后接上行音"的样本；指数衰减避免爆音。 */
    private fun doubleTone(f1: Float, f2: Float, durationSec: Double, volume: Double): FloatArray {
        val sampleRate = 22050
        val total = (durationSec * sampleRate).toInt()
        val split = if (f2 > 0f) total / 3 else total
        return FloatArray(total) { i ->
            val freq = if (i < split) f1 else if (f2 > 0f) f2 else f1
            val t = i / sampleRate.toDouble()
            val envelope = exp(-6.0 * t / durationSec)
            (sin(2.0 * PI * freq * t) * envelope * volume).toFloat()
        }
    }

    /** 写标准 16-bit 单声道 PCM WAV。 */
    private fun writeWav(file: File, samples: FloatArray) {
        val sampleRate = 22050
        val dataSize = samples.size * 2
        val header = ByteArrayOutputStream(44 + dataSize)
        fun str(s: String) = header.write(s.toByteArray(Charsets.US_ASCII))
        fun int(v: Int) {
            header.write(v and 0xFF)
            header.write((v shr 8) and 0xFF)
            header.write((v shr 16) and 0xFF)
            header.write((v shr 24) and 0xFF)
        }
        fun short(v: Int) {
            header.write(v and 0xFF)
            header.write((v shr 8) and 0xFF)
        }
        str("RIFF"); int(36 + dataSize); str("WAVE")
        str("fmt "); int(16); short(1); short(1); int(sampleRate)
        int(sampleRate * 2); short(2); short(16)
        str("data"); int(dataSize)
        for (s in samples) {
            val v = (s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt()
            short(v)
        }
        FileOutputStream(file).use { it.write(header.toByteArray()) }
    }
}

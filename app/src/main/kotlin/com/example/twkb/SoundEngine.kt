package com.example.twkb

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import kotlin.random.Random

/** Low-latency typewriter sounds. Samples are preloaded; play() is just a SoundPool call. */
class SoundEngine(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("twkb", Context.MODE_PRIVATE)

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val keyIds = intArrayOf(
        pool.load(ctx, R.raw.key1, 1),
        pool.load(ctx, R.raw.key2, 1),
        pool.load(ctx, R.raw.key3, 1),
    )
    private val spaceId = pool.load(ctx, R.raw.space, 1)
    private val delId = pool.load(ctx, R.raw.del, 1)
    private val enterId = pool.load(ctx, R.raw.enter, 1)

    fun play(kind: Int) {
        if (!prefs.getBoolean("sound", true)) return
        val vol = prefs.getFloat("volume", 0.8f)
        val id = when (kind) {
            KeyKind.SPACE -> spaceId
            KeyKind.DEL -> delId
            KeyKind.ENTER -> enterId
            else -> keyIds[Random.nextInt(keyIds.size)]
        }
        // tiny pitch jitter so repeated keys don't sound machine-gun identical
        val rate = 0.96f + Random.nextFloat() * 0.08f
        pool.play(id, vol, vol, 1, 0, rate)
    }

    fun release() = pool.release()
}

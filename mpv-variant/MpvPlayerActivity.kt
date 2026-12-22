package com.novafx.player.mpv

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import `is`.xyz.mpv.MPVLib
import java.io.File

/**
 * Reference Activity demonstrating how to wire MpvUpscaleEngine with mpv-android's MPVView.
 * Copy assets/shaders/* into filesDir/shaders on first run before applying GLSL shaders.
 */
class MpvPlayerActivity : AppCompatActivity() {

    private lateinit var engine: MpvUpscaleEngine
    private var currentPreset = MpvPreset.FSR

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val shadersDir = File(filesDir, "shaders").apply { mkdirs() }
        copyAssetShadersIfNeeded(shadersDir)
        engine = MpvUpscaleEngine(shadersDir.absolutePath)

        // Note: Initialize your MPVView from mpv-android AAR here and call:
        // mpvView.initialize(filesDir.absolutePath, cacheDir.absolutePath)
        // intent?.data?.toString()?.let { mpvView.playFile(it) }
        // engine.applyPreset(currentPreset)
        Toast.makeText(this, "MPV backend готов: ${shadersDir.absolutePath}", Toast.LENGTH_SHORT).show()
    }

    private fun copyAssetShadersIfNeeded(targetDir: File) {
        val list = try { assets.list("shaders") ?: emptyArray() } catch (_: Exception) { emptyArray() }
        for (name in list) {
            val out = File(targetDir, name)
            if (!out.exists()) {
                assets.open("shaders/$name").use { input ->
                    out.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }

    fun showPresetDialog() {
        val items = MpvPreset.entries.map { "${it.title} — ${it.description}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("mpv / libplacebo апскейлер")
            .setSingleChoiceItems(items, currentPreset.ordinal) { d, which ->
                currentPreset = MpvPreset.entries[which]
                engine.applyPreset(currentPreset)
                d.dismiss()
            }
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        try { MPVLib.destroy() } catch (_: Exception) {}
    }
}

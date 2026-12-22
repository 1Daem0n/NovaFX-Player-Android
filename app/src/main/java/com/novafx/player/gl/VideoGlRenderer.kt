package com.novafx.player.gl

import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import android.view.Surface
import com.novafx.player.model.AspectMode
import com.novafx.player.model.ScaleFactor
import com.novafx.player.model.UpscaleMode
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.roundToInt

class VideoGlRenderer(
    private val onSurfaceReady: (Surface) -> Unit,
    private val onFrameAvailableRequest: () -> Unit,
    private val onStatsUpdate: (StatsSnapshot) -> Unit
) : GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    data class StatsSnapshot(
        val fps: Int,
        val srcW: Int,
        val srcH: Int,
        val upW: Int,
        val upH: Int,
        val mode: UpscaleMode,
        val scaleFactor: ScaleFactor
    )

    private val tag = "NovaFX-Renderer"

    @Volatile var upscaleMode: UpscaleMode = UpscaleMode.FSR_1_0
    @Volatile var scaleFactor: ScaleFactor = ScaleFactor.X1_0
    @Volatile var sharpness: Float = 0.65f
    @Volatile var aspectMode: AspectMode = AspectMode.FIT
    @Volatile var splitEnabled: Boolean = false
    @Volatile var splitPos: Float = 0.5f
    @Volatile var zoomScale: Float = 1.0f
    @Volatile var lastNdcX: Float = 1.0f

    @Volatile private var videoWidth: Int = 0
    @Volatile private var videoHeight: Int = 0
    @Volatile private var pixelAspect: Float = 1.0f

    private var surfaceWidth: Int = 1
    private var surfaceHeight: Int = 1
    private var maxTexSize: Int = 4096

    private val frameAvailable = AtomicBoolean(false)
    private var oesTexId: Int = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var videoSurface: Surface? = null
    private val stMatrix = FloatArray(16)

    private var pass0Program = 0
    private var pass1Program = 0
    private var pass2Program = 0

    // Uniform locations
    private var uPass0STMatrix = -1
    private var uPass0ExtTex = -1

    private var uPass1SrcTex = -1
    private var uPass1SrcSize = -1
    private var uPass1Mode = -1
    private var uPass1Sharpness = -1

    private var uPass2SrcTex = -1
    private var uPass2UpTex = -1
    private var uPass2UpTexSize = -1
    private var uPass2ViewSize = -1
    private var uPass2HasUp = -1
    private var uPass2Mode = -1
    private var uPass2Sharpness = -1
    private var uPass2SsFactor = -1
    private var uPass2SplitEnabled = -1
    private var uPass2SplitPos = -1

    private var fboSrc: GlUtils.FboTarget? = null
    private var fboUp: GlUtils.FboTarget? = null

    private val fullQuadCoords = floatArrayOf(
        -1f, -1f,
         1f, -1f,
        -1f,  1f,
         1f,  1f
    )
    private val quadUv = floatArrayOf(
        0f, 0f,
        1f, 0f,
        0f, 1f,
        1f, 1f
    )
    private val fullQuadBuf: FloatBuffer = GlUtils.createFloatBuffer(fullQuadCoords)
    private val uvBuf: FloatBuffer = GlUtils.createFloatBuffer(quadUv)
    private val fittedQuadArr = FloatArray(8)
    private val fittedQuadBuf: FloatBuffer = GlUtils.createFloatBuffer(fullQuadCoords)

    private var frameCounter = 0
    private var lastStatsTimeMs = 0L

    init {
        Matrix.setIdentityM(stMatrix, 0)
    }

    fun setVideoSize(width: Int, height: Int, pixelWidthHeightRatio: Float) {
        if (width > 0 && height > 0) {
            videoWidth = width
            videoHeight = height
            pixelAspect = if (pixelWidthHeightRatio > 0f) pixelWidthHeightRatio else 1.0f
            onFrameAvailableRequest()
        }
    }

    override fun onFrameAvailable(st: SurfaceTexture?) {
        frameAvailable.set(true)
        onFrameAvailableRequest()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        maxTexSize = GlUtils.getMaxTextureSize()

        pass0Program = GlUtils.linkProgram(GlShaders.PASS0_VERTEX, GlShaders.PASS0_FRAGMENT)
        pass1Program = GlUtils.linkProgram(GlShaders.FULLSCREEN_VERTEX, GlShaders.PASS1_FRAGMENT)
        pass2Program = GlUtils.linkProgram(GlShaders.FULLSCREEN_VERTEX, GlShaders.PASS2_FRAGMENT)

        uPass0STMatrix = GLES30.glGetUniformLocation(pass0Program, "uSTMatrix")
        uPass0ExtTex = GLES30.glGetUniformLocation(pass0Program, "uExtTex")

        uPass1SrcTex = GLES30.glGetUniformLocation(pass1Program, "uSrcTex")
        uPass1SrcSize = GLES30.glGetUniformLocation(pass1Program, "uSrcSize")
        uPass1Mode = GLES30.glGetUniformLocation(pass1Program, "uPass1Mode")
        uPass1Sharpness = GLES30.glGetUniformLocation(pass1Program, "uSharpness")

        uPass2SrcTex = GLES30.glGetUniformLocation(pass2Program, "uSrcTex")
        uPass2UpTex = GLES30.glGetUniformLocation(pass2Program, "uUpscaleTex")
        uPass2UpTexSize = GLES30.glGetUniformLocation(pass2Program, "uUpTexSize")
        uPass2ViewSize = GLES30.glGetUniformLocation(pass2Program, "uViewSize")
        uPass2HasUp = GLES30.glGetUniformLocation(pass2Program, "uHasUpscalePass")
        uPass2Mode = GLES30.glGetUniformLocation(pass2Program, "uPass2Mode")
        uPass2Sharpness = GLES30.glGetUniformLocation(pass2Program, "uSharpness")
        uPass2SsFactor = GLES30.glGetUniformLocation(pass2Program, "uSsFactor")
        uPass2SplitEnabled = GLES30.glGetUniformLocation(pass2Program, "uSplitEnabled")
        uPass2SplitPos = GLES30.glGetUniformLocation(pass2Program, "uSplitPos")

        fboSrc = null
        fboUp = null

        oesTexId = GlUtils.createExternalOesTexture()
        val st = SurfaceTexture(oesTexId)
        st.setOnFrameAvailableListener(this)
        surfaceTexture = st
        val surface = Surface(st)
        videoSurface = surface
        onSurfaceReady(surface)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = max(width, 1)
        surfaceHeight = max(height, 1)
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        val st = surfaceTexture ?: return
        if (frameAvailable.compareAndSet(true, false)) {
            try {
                st.updateTexImage()
                st.getTransformMatrix(stMatrix)
            } catch (e: Exception) {
                Log.w(tag, "updateTexImage failed: ${e.message}")
            }
        }

        val srcW = videoWidth
        val srcH = videoHeight
        if (srcW <= 0 || srcH <= 0) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }

        val (clampedSrcW, clampedSrcH) = clampKeepAspect(srcW, srcH, maxTexSize)
        ensureSrcFbo(clampedSrcW, clampedSrcH)
        val srcFbo = fboSrc ?: return

        // -------- PASS 0: External OES -> FBO_SRC (resolves transform/padding cleanly) --------
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, srcFbo.fboId)
        GLES30.glViewport(0, 0, srcFbo.width, srcFbo.height)
        GLES30.glUseProgram(pass0Program)
        GLES30.glUniformMatrix4fv(uPass0STMatrix, 1, false, stMatrix, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES30.glUniform1i(uPass0ExtTex, 0)
        drawQuad(fullQuadBuf)

        // Compute displayed video quad inside viewport
        val (rectW, rectH, ndcX, ndcY) = computeDisplayRect(srcW, srcH)
        lastNdcX = ndcX
        val mode = upscaleMode
        val ss = scaleFactor
        val needsUpscalePass = (mode != UpscaleMode.OFF) || (ss.factor > 1.05f)

        var activeUpFbo: GlUtils.FboTarget? = null
        if (needsUpscalePass) {
            val desiredW = (rectW * ss.factor).roundToInt().coerceAtLeast(srcFbo.width.coerceAtMost(surfaceWidth))
            val desiredH = (rectH * ss.factor).roundToInt().coerceAtLeast(srcFbo.height.coerceAtMost(surfaceHeight))
            val (upW, upH) = clampKeepAspect(desiredW, desiredH, maxTexSize)
            ensureUpFbo(upW, upH)
            activeUpFbo = fboUp

            if (activeUpFbo != null) {
                // -------- PASS 1: Spatial Upscale -> FBO_UP --------
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, activeUpFbo.fboId)
                GLES30.glViewport(0, 0, activeUpFbo.width, activeUpFbo.height)
                GLES30.glUseProgram(pass1Program)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcFbo.texId)
                GLES30.glUniform1i(uPass1SrcTex, 0)
                GLES30.glUniform2f(uPass1SrcSize, srcFbo.width.toFloat(), srcFbo.height.toFloat())
                GLES30.glUniform1i(uPass1Mode, mode.pass1Mode)
                GLES30.glUniform1f(uPass1Sharpness, sharpness)
                drawQuad(fullQuadBuf)
            }
        }

        // -------- PASS 2: RCAS / CAS / SSAA / A-B Compare -> Screen --------
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        fittedQuadArr[0] = -ndcX; fittedQuadArr[1] = -ndcY
        fittedQuadArr[2] =  ndcX; fittedQuadArr[3] = -ndcY
        fittedQuadArr[4] = -ndcX; fittedQuadArr[5] =  ndcY
        fittedQuadArr[6] =  ndcX; fittedQuadArr[7] =  ndcY
        fittedQuadBuf.clear()
        fittedQuadBuf.put(fittedQuadArr)
        fittedQuadBuf.position(0)

        GLES30.glUseProgram(pass2Program)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcFbo.texId)
        GLES30.glUniform1i(uPass2SrcTex, 0)

        val upTexToBind = activeUpFbo?.texId ?: srcFbo.texId
        val upW = activeUpFbo?.width ?: srcFbo.width
        val upH = activeUpFbo?.height ?: srcFbo.height

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, upTexToBind)
        GLES30.glUniform1i(uPass2UpTex, 1)
        GLES30.glUniform2f(uPass2UpTexSize, upW.toFloat(), upH.toFloat())
        GLES30.glUniform2f(uPass2ViewSize, rectW.coerceAtLeast(1f), rectH.coerceAtLeast(1f))
        GLES30.glUniform1i(uPass2HasUp, if (activeUpFbo != null) 1 else 0)
        GLES30.glUniform1i(uPass2Mode, mode.pass2Mode)
        GLES30.glUniform1f(uPass2Sharpness, sharpness)
        GLES30.glUniform1f(uPass2SsFactor, ss.factor)
        GLES30.glUniform1i(uPass2SplitEnabled, if (splitEnabled) 1 else 0)
        GLES30.glUniform1f(uPass2SplitPos, splitPos.coerceIn(0.05f, 0.95f))

        drawQuad(fittedQuadBuf)

        // Update stats ~once per second
        frameCounter++
        val now = System.currentTimeMillis()
        if (lastStatsTimeMs == 0L) lastStatsTimeMs = now
        val elapsed = now - lastStatsTimeMs
        if (elapsed >= 900L) {
            val fps = ((frameCounter * 1000L) / max(elapsed, 1L)).toInt()
            frameCounter = 0
            lastStatsTimeMs = now
            onStatsUpdate(
                StatsSnapshot(
                    fps = fps,
                    srcW = srcW,
                    srcH = srcH,
                    upW = upW,
                    upH = upH,
                    mode = mode,
                    scaleFactor = ss
                )
            )
        }
    }

    private fun drawQuad(posBuf: FloatBuffer) {
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, posBuf)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 0, uvBuf)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
    }

    private data class RectSpec(val pxW: Float, val pxH: Float, val ndcX: Float, val ndcY: Float)

    private fun computeDisplayRect(srcW: Int, srcH: Int): RectSpec {
        val viewW = surfaceWidth.toFloat()
        val viewH = surfaceHeight.toFloat()
        val viewAspect = viewW / max(viewH, 1f)
        val vidAspect = (srcW * pixelAspect) / max(srcH.toFloat(), 1f)

        var sx = 1f
        var sy = 1f
        when (aspectMode) {
            AspectMode.FIT -> {
                if (vidAspect > viewAspect) {
                    sy = viewAspect / vidAspect
                } else {
                    sx = vidAspect / viewAspect
                }
            }
            AspectMode.FILL -> {
                if (vidAspect > viewAspect) {
                    sx = vidAspect / viewAspect
                } else {
                    sy = viewAspect / vidAspect
                }
            }
            AspectMode.STRETCH -> {
                sx = 1f; sy = 1f
            }
            AspectMode.RATIO_16_9 -> {
                val target = 16f / 9f
                if (target > viewAspect) {
                    sy = viewAspect / target
                } else {
                    sx = target / viewAspect
                }
            }
            AspectMode.ORIGINAL -> {
                sx = (srcW * pixelAspect) / max(viewW, 1f)
                sy = srcH.toFloat() / max(viewH, 1f)
            }
        }
        val z = zoomScale.coerceIn(1.0f, 3.0f)
        sx *= z
        sy *= z
        return RectSpec(pxW = viewW * sx, pxH = viewH * sy, ndcX = sx, ndcY = sy)
    }

    private fun ensureSrcFbo(w: Int, h: Int) {
        val cur = fboSrc
        if (cur != null && cur.width == w && cur.height == h) return
        cur?.release()
        fboSrc = try {
            GlUtils.createFbo(w, h)
        } catch (e: Exception) {
            Log.e(tag, "createFbo SRC failed: ${e.message}")
            null
        }
    }

    private fun ensureUpFbo(w: Int, h: Int) {
        val cur = fboUp
        if (cur != null && cur.width == w && cur.height == h) return
        cur?.release()
        fboUp = try {
            GlUtils.createFbo(w, h)
        } catch (e: Exception) {
            Log.e(tag, "createFbo UP failed: ${e.message}")
            null
        }
    }

    private fun clampKeepAspect(w: Int, h: Int, maxDim: Int): Pair<Int, Int> {
        val safeW = max(w, 2)
        val safeH = max(h, 2)
        val largest = max(safeW, safeH)
        if (largest <= maxDim) return safeW to safeH
        val scale = maxDim.toFloat() / largest.toFloat()
        return max((safeW * scale).roundToInt(), 2) to max((safeH * scale).roundToInt(), 2)
    }

    fun releaseOnGlThread() {
        fboSrc?.release(); fboSrc = null
        fboUp?.release(); fboUp = null
        if (pass0Program != 0) { GLES30.glDeleteProgram(pass0Program); pass0Program = 0 }
        if (pass1Program != 0) { GLES30.glDeleteProgram(pass1Program); pass1Program = 0 }
        if (pass2Program != 0) { GLES30.glDeleteProgram(pass2Program); pass2Program = 0 }
        if (oesTexId != 0) { GLES30.glDeleteTextures(1, intArrayOf(oesTexId), 0); oesTexId = 0 }
        videoSurface?.release(); videoSurface = null
        surfaceTexture?.release(); surfaceTexture = null
    }
}

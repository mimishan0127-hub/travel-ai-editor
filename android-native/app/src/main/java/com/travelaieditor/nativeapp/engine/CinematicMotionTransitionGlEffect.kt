package com.travelaieditor.nativeapp.engine

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram

/**
 * Upgraded OpenGL ES 2.0 GPU Shader for:
 * 1. Smooth Ken Burns slow push-in (1.00x -> 1.07x)
 * 2. TRUE Dual-Clip Overlap Blending (uploads previous clip's tail frame to GL_TEXTURE1!)
 *    for 12 real two-frame transitions (cross_dissolve, blend_luma, blend_whip_left/right,
 *    blend_zoom_in/out, blend_dream_blur, blend_light_leak, blend_film_burn, blend_prism_split,
 *    blend_curtain, blend_radial)!
 * 3. Full 50-transition GPU coverage across all 5 categories.
 */
@UnstableApi
class CinematicMotionTransitionGlEffect(
    private val clipDurationSec: Float,
    private val transitionInId: String,
    private val transitionOutId: String,
    private val kenBurnsEnabled: Boolean,
    private val prevTailBitmap: Bitmap? = null,
    private val baseZoom: Float = 1.0f,
    private val panX: Float = 0f,
    private val panEndX: Float = panX,
    private val panY: Float = 0f,
    private val transitionInDurSec: Float = 0.62f,
    private val transitionOutDurSec: Float = 0.62f
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        val safeClip = clipDurationSec.coerceAtLeast(0.5f)
        return MotionTransitionShaderProgram(
            useHdr = useHdr,
            clipDurationSec = safeClip,
            inMode = mapTransitionToShaderMode(transitionInId),
            outMode = mapTransitionToShaderMode(transitionOutId),
            kenBurnsEnabled = kenBurnsEnabled,
            prevTailBitmap = prevTailBitmap,
            baseZoom = baseZoom.coerceIn(1.0f, 2.2f),
            panX = panX.coerceIn(-0.45f, 0.45f),
            panEndX = panEndX.coerceIn(-0.45f, 0.45f),
            panY = panY.coerceIn(-0.45f, 0.45f),
            transitionInDurSec = kotlin.math.min(transitionInDurSec, safeClip * 0.85f).coerceIn(0.25f, 5.00f),
            transitionOutDurSec = kotlin.math.min(transitionOutDurSec, safeClip * 0.85f).coerceIn(0.25f, 5.00f)
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return !kenBurnsEnabled &&
            baseZoom <= 1.01f &&
            kotlin.math.abs(panX) < 0.01f &&
            kotlin.math.abs(panEndX) < 0.01f &&
            kotlin.math.abs(panY) < 0.01f &&
            transitionInId == "hard_cut" &&
            transitionOutId == "hard_cut"
    }

    companion object {
        fun isDualBlendTransition(id: String): Boolean = id == "cross_dissolve" || id.startsWith("blend_")

        fun mapTransitionToShaderMode(id: String): Int = when (id) {
            "hard_cut" -> 0
            // 1..19 Single-clip cinematic / geometric / style transitions
            "fade_black", "dissolve", "soft_vignette_fade" -> 1
            "fade_white", "cinema_flash", "film_flash" -> 2
            "dip_warm" -> 3
            "zoom_in" -> 4
            "zoom_out", "squeeze_h" -> 5
            "whip_pan_left", "slide_left" -> 6
            "whip_pan_right", "slide_right" -> 7
            "smooth_up", "slide_up" -> 8
            "smooth_down", "slide_down" -> 9
            "wipe_left" -> 10
            "wipe_right" -> 11
            "wipe_up" -> 12
            "wipe_down" -> 13
            "smooth_rotate", "diag_tr" -> 14
            "circle_open", "circle_close", "rect_crop", "radial_scan", "diamond_open" -> 15
            "horz_open" -> 16
            "smooth_blur", "halftone_fade" -> 17
            "pixelize" -> 18
            "dip_teal" -> 19
            "glitch_rgb" -> 32
            "spin_zoom", "kaleidoscope" -> 33
            // 20..31 TRUE DUAL-CLIP OVERLAP BLENDING!
            "cross_dissolve" -> 20
            "blend_luma" -> 21
            "blend_whip_left" -> 22
            "blend_whip_right" -> 23
            "blend_zoom_in" -> 24
            "blend_zoom_out" -> 25
            "blend_dream_blur" -> 26
            "blend_light_leak" -> 27
            "blend_film_burn" -> 28
            "blend_prism_split" -> 29
            "blend_curtain" -> 30
            "blend_radial" -> 31
            else -> 20
        }
    }
}

@UnstableApi
private class MotionTransitionShaderProgram(
    useHdr: Boolean,
    private val clipDurationSec: Float,
    private val inMode: Int,
    private val outMode: Int,
    private val kenBurnsEnabled: Boolean,
    private val prevTailBitmap: Bitmap?,
    private val baseZoom: Float,
    private val panX: Float,
    private val panEndX: Float,
    private val panY: Float,
    private val transitionInDurSec: Float,
    private val transitionOutDurSec: Float
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram: GlProgram
    private var firstPtsUs: Long = -1L
    private var prevTexId: Int = 0

    init {
        try {
            glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        if (prevTexId == 0 && prevTailBitmap != null && !prevTailBitmap.isRecycled) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            prevTexId = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, prevTexId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, prevTailBitmap, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        if (firstPtsUs < 0L) firstPtsUs = presentationTimeUs
        val elapsedSec = ((presentationTimeUs - firstPtsUs).coerceAtLeast(0L)) / 1_000_000f
        val normProgress = (elapsedSec / clipDurationSec).coerceIn(0f, 1f)

        val inProg = if (inMode == 0) 1f else (elapsedSec / transitionInDurSec).coerceIn(0f, 1f)
        val remainSec = (clipDurationSec - elapsedSec).coerceAtLeast(0f)
        val outProg = if (outMode == 0) 1f else (remainSec / transitionOutDurSec).coerceIn(0f, 1f)

        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setSamplerTexIdUniform("uPrevTexSampler", if (prevTexId != 0) prevTexId else inputTexId, 1)
            glProgram.setIntUniform("uHasPrev", if (prevTexId != 0) 1 else 0)
            glProgram.setFloatUniform("uClipProg", normProgress)
            glProgram.setIntUniform("uKenBurns", if (kenBurnsEnabled) 1 else 0)
            glProgram.setFloatUniform("uBaseZoom", baseZoom)
            val smoothT = normProgress * normProgress * (3f - 2f * normProgress)
            val dynamicPanX = panX + (panEndX - panX) * smoothT
            glProgram.setFloatUniform("uPanX", dynamicPanX)
            glProgram.setFloatUniform("uPanY", panY)
            glProgram.setIntUniform("uInMode", inMode)
            glProgram.setFloatUniform("uInProg", inProg)
            glProgram.setIntUniform("uOutMode", outMode)
            glProgram.setFloatUniform("uOutProg", outProg)
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        // v20.0: never recycle caller-owned prevTailBitmap; release GL texture & program independently
        var firstErr: Exception? = null
        try {
            super.release()
        } catch (e: Exception) {
            firstErr = e
        }
        try {
            if (prevTexId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(prevTexId), 0)
                prevTexId = 0
            }
        } catch (e: Exception) {
            if (firstErr == null) firstErr = e
        }
        try {
            glProgram.delete()
        } catch (e: Exception) {
            if (firstErr == null) firstErr = e
        }
        if (firstErr != null) throw VideoFrameProcessingException(firstErr)
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplingCoord;
            void main() {
              gl_Position = aFramePosition;
              vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform sampler2D uPrevTexSampler;
            uniform int uHasPrev;
            uniform float uClipProg;
            uniform int uKenBurns;
            uniform float uBaseZoom;
            uniform float uPanX;
            uniform float uPanY;
            uniform int uInMode;
            uniform float uInProg;
            uniform int uOutMode;
            uniform float uOutProg;
            varying vec2 vTexSamplingCoord;

            float easeInOut(float t) {
              float x = clamp(t, 0.0, 1.0);
              return x * x * (3.0 - 2.0 * x);
            }

            float easeOut(float t) {
              float inv = 1.0 - clamp(t, 0.0, 1.0);
              return 1.0 - inv * inv * inv;
            }

            vec4 sampleCurBlur(vec2 uv, float radius) {
              vec4 c = texture2D(uTexSampler, uv) * 0.4;
              c += texture2D(uTexSampler, clamp(uv + vec2(radius, 0.0), 0.0, 1.0)) * 0.15;
              c += texture2D(uTexSampler, clamp(uv - vec2(radius, 0.0), 0.0, 1.0)) * 0.15;
              c += texture2D(uTexSampler, clamp(uv + vec2(0.0, radius), 0.0, 1.0)) * 0.15;
              c += texture2D(uTexSampler, clamp(uv - vec2(0.0, radius), 0.0, 1.0)) * 0.15;
              return c;
            }

            vec4 samplePrev(vec2 uv) {
              // Android Bitmap upload has Y inverted relative to GL Video Texture
              vec2 flipped = vec2(clamp(uv.x, 0.0, 1.0), clamp(1.0 - uv.y, 0.0, 1.0));
              return texture2D(uPrevTexSampler, flipped);
            }

            void main() {
              vec2 uv = vTexSamplingCoord;

              float kbScale = (uKenBurns == 1) ? (1.0 + 0.07 * uClipProg) : 1.0;
              float totalZoom = max(1.0, uBaseZoom) * kbScale;
              if (totalZoom > 1.001) {
                float maxShift = 0.5 - 0.5 / totalZoom;
                vec2 shift = vec2(clamp(-uPanX, -maxShift, maxShift), clamp(uPanY, -maxShift, maxShift));
                uv = (uv - 0.5) / totalZoom + 0.5 + shift;
              }

              float activeT = 1.0;
              int mode = 0;
              if (uInMode != 0 && uInProg < 0.999) {
                mode = uInMode;
                activeT = easeInOut(uInProg);
              } else if (uOutMode != 0 && uOutProg < 0.999) {
                mode = uOutMode;
                activeT = easeOut(uOutProg);
              }

              float invT = 1.0 - activeT;
              vec2 cuv = clamp(uv, 0.0, 1.0);
              vec4 curC = texture2D(uTexSampler, cuv);
              vec4 col = curC;

              if (mode == 0) {
                col = curC;
              } else if (mode >= 20 && mode <= 31 && uHasPrev == 1 && mode == uInMode) {
                // ===== TRUE DUAL-CLIP OVERLAP BLENDING =====
                vec4 prevC = samplePrev(cuv);
                if (mode == 20) {
                  // Cross Dissolve
                  col = mix(prevC, curC, activeT);
                } else if (mode == 21) {
                  // Luma Key Blend (bright highlights emerge first)
                  float lum = dot(curC.rgb, vec3(0.299, 0.587, 0.114));
                  float m = smoothstep(invT - 0.15, invT + 0.15, lum * 0.8 + activeT * 0.45);
                  col = mix(prevC, curC, m);
                } else if (mode == 22) {
                  // Dual Whip-Pan Left
                  float sx = uv.x + activeT;
                  if (sx < 1.0) {
                    col = samplePrev(vec2(sx, uv.y));
                  } else {
                    col = sampleCurBlur(vec2(sx - 1.0, uv.y), 0.015 * sin(activeT * 3.14159));
                  }
                } else if (mode == 23) {
                  // Dual Whip-Pan Right
                  float sx = uv.x - activeT;
                  if (sx > 0.0) {
                    col = samplePrev(vec2(sx, uv.y));
                  } else {
                    col = sampleCurBlur(vec2(sx + 1.0, uv.y), 0.015 * sin(activeT * 3.14159));
                  }
                } else if (mode == 24) {
                  // Dual Zoom-Through In
                  vec2 puv = (cuv - 0.5) / (1.0 + activeT * 0.65) + 0.5;
                  vec2 nuv = (cuv - 0.5) / (0.65 + activeT * 0.35) + 0.5;
                  col = mix(samplePrev(puv), sampleCurBlur(clamp(nuv, 0.0, 1.0), 0.012 * invT), activeT);
                } else if (mode == 25) {
                  // Dual Zoom-Through Out
                  vec2 puv = (cuv - 0.5) / (1.0 - activeT * 0.35) + 0.5;
                  vec2 nuv = (cuv - 0.5) / (1.45 - activeT * 0.45) + 0.5;
                  col = mix(samplePrev(puv), sampleCurBlur(clamp(nuv, 0.0, 1.0), 0.012 * invT), activeT);
                } else if (mode == 26) {
                  // Dreamy Blur Crossfade
                  float bAmt = sin(activeT * 3.14159) * 0.025;
                  vec4 bc = sampleCurBlur(cuv, bAmt);
                  col = mix(prevC, bc, activeT);
                } else if (mode == 27) {
                  // Golden Film Light-Leak Blend
                  float flash = sin(activeT * 3.14159);
                  vec3 leak = vec3(1.0, 0.72, 0.35) * flash * 0.75 * (0.4 + 0.6 * cuv.x);
                  col = vec4(mix(prevC.rgb, curC.rgb, activeT) + leak, 1.0);
                } else if (mode == 28) {
                  // Warm Film Burn Blend
                  float flash = sin(activeT * 3.14159);
                  vec3 burn = vec3(1.0, 0.42, 0.12) * flash * 0.85;
                  col = vec4(mix(prevC.rgb, curC.rgb, activeT) + burn, 1.0);
                } else if (mode == 29) {
                  // Optical Prism RGB Split Blend
                  float shift = sin(activeT * 3.14159) * 0.032;
                  vec3 splitCur = vec3(
                    texture2D(uTexSampler, clamp(cuv + vec2(shift, 0.0), 0.0, 1.0)).r,
                    curC.g,
                    texture2D(uTexSampler, clamp(cuv - vec2(shift, 0.0), 0.0, 1.0)).b
                  );
                  col = vec4(mix(prevC.rgb, splitCur, activeT), 1.0);
                } else if (mode == 30) {
                  // Dual Cinema Curtain Split
                  float d = abs(cuv.x - 0.5);
                  float m = 1.0 - smoothstep(activeT * 0.55 - 0.03, activeT * 0.55 + 0.03, d);
                  col = mix(prevC, curC, m);
                } else if (mode == 31) {
                  // Dual Radial Aperture Mix
                  float d = length(cuv - 0.5);
                  float m = 1.0 - smoothstep(activeT * 0.82 - 0.04, activeT * 0.82 + 0.04, d);
                  col = mix(prevC, curC, m);
                }
              } else if (mode == 1 || mode == 20) {
                col.rgb *= activeT;
              } else if (mode == 2) {
                col.rgb = mix(vec3(1.0), curC.rgb, activeT);
              } else if (mode == 3) {
                col.rgb = mix(vec3(0.18, 0.13, 0.08), curC.rgb, activeT);
              } else if (mode == 19) {
                col.rgb = mix(vec3(0.03, 0.14, 0.18), curC.rgb, activeT);
              } else if (mode == 4) {
                float z = 1.0 + 0.35 * invT;
                vec2 zuv = (uv - 0.5) / z + 0.5;
                col = sampleCurBlur(clamp(zuv, 0.0, 1.0), 0.012 * invT);
                col.rgb *= (0.35 + 0.65 * activeT);
              } else if (mode == 5) {
                float z = 1.0 - 0.28 * invT;
                vec2 zuv = (uv - 0.5) / max(0.5, z) + 0.5;
                col = sampleCurBlur(clamp(zuv, 0.0, 1.0), 0.01 * invT);
                col.rgb *= (0.35 + 0.65 * activeT);
              } else if (mode == 6) {
                vec2 suv = vec2(uv.x - invT * 0.45, uv.y);
                col = sampleCurBlur(clamp(suv, 0.0, 1.0), 0.015 * invT);
                col.rgb *= (0.3 + 0.7 * activeT);
              } else if (mode == 7) {
                vec2 suv = vec2(uv.x + invT * 0.45, uv.y);
                col = sampleCurBlur(clamp(suv, 0.0, 1.0), 0.015 * invT);
                col.rgb *= (0.3 + 0.7 * activeT);
              } else if (mode == 8) {
                vec2 suv = vec2(uv.x, uv.y - invT * 0.45);
                col = sampleCurBlur(clamp(suv, 0.0, 1.0), 0.015 * invT);
                col.rgb *= (0.3 + 0.7 * activeT);
              } else if (mode == 9) {
                vec2 suv = vec2(uv.x, uv.y + invT * 0.45);
                col = sampleCurBlur(clamp(suv, 0.0, 1.0), 0.015 * invT);
                col.rgb *= (0.3 + 0.7 * activeT);
              } else if (mode == 10) {
                col.rgb *= (1.0 - smoothstep(activeT - 0.04, activeT + 0.04, cuv.x));
              } else if (mode == 11) {
                col.rgb *= smoothstep(invT - 0.04, invT + 0.04, cuv.x);
              } else if (mode == 12) {
                col.rgb *= (1.0 - smoothstep(activeT - 0.04, activeT + 0.04, cuv.y));
              } else if (mode == 13) {
                col.rgb *= smoothstep(invT - 0.04, invT + 0.04, cuv.y);
              } else if (mode == 14) {
                col.rgb *= (1.0 - smoothstep(activeT - 0.06, activeT + 0.06, (cuv.x + cuv.y) * 0.5));
              } else if (mode == 15) {
                col.rgb *= (1.0 - smoothstep(activeT * 0.78 - 0.04, activeT * 0.78 + 0.04, length(cuv - 0.5)));
              } else if (mode == 16) {
                col.rgb *= (1.0 - smoothstep(activeT * 0.55 - 0.03, activeT * 0.55 + 0.03, abs(cuv.x - 0.5)));
              } else if (mode == 17) {
                col = sampleCurBlur(cuv, 0.025 * invT);
                col.rgb *= (0.4 + 0.6 * activeT);
              } else if (mode == 18) {
                float cells = mix(14.0, 260.0, activeT);
                col = texture2D(uTexSampler, clamp(floor(cuv * cells) / cells, 0.0, 1.0));
                col.rgb *= (0.45 + 0.55 * activeT);
              } else if (mode == 32) {
                float shift = invT * 0.05;
                col = vec4(
                  texture2D(uTexSampler, clamp(cuv + vec2(shift, 0.0), 0.0, 1.0)).r,
                  curC.g,
                  texture2D(uTexSampler, clamp(cuv - vec2(shift, 0.0), 0.0, 1.0)).b,
                  1.0
                );
              } else if (mode == 33) {
                float ang = invT * 1.4;
                vec2 p = cuv - 0.5;
                vec2 ruv = vec2(p.x * cos(ang) - p.y * sin(ang), p.x * sin(ang) + p.y * cos(ang)) / (1.0 + invT * 0.4) + 0.5;
                col = sampleCurBlur(clamp(ruv, 0.0, 1.0), 0.012 * invT);
                col.rgb *= (0.35 + 0.65 * activeT);
              }

              gl_FragColor = vec4(clamp(col.rgb, 0.0, 1.0), 1.0);
            }
        """
    }
}

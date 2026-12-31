package com.travelaieditor.nativeapp.engine

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram

/**
 * Real-time OpenGL ES 2.0 20-LUT Color Grading GlEffect for AndroidX Media3.
 * Works identically for BOTH ExoPlayer live preview and Media3 Transformer hardware export,
 * mirroring the exact 20 LUT math formulas from backend/app/services/lut_generator.py!
 */
@UnstableApi
class LutGlEffect(
    private val lutIndex: Int,
    private val intensity: Float,
    private val exposure: Float = 0f,
    private val contrast: Float = 0f,
    private val warmth: Float = 0f
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return LutShaderProgram(useHdr, lutIndex, intensity, exposure, contrast, warmth)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return intensity <= 0.02f &&
            kotlin.math.abs(exposure) < 0.01f &&
            kotlin.math.abs(contrast) < 0.01f &&
            kotlin.math.abs(warmth) < 0.01f
    }
}

@UnstableApi
private class LutShaderProgram(
    useHdr: Boolean,
    private val lutIndex: Int,
    private val intensity: Float,
    private val exposure: Float,
    private val contrast: Float,
    private val warmth: Float
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram: GlProgram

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
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setIntUniform("uLutId", lutIndex)
            glProgram.setFloatUniform("uIntensity", intensity.coerceIn(0f, 1f))
            glProgram.setFloatUniform("uExposure", exposure.coerceIn(-0.6f, 0.6f))
            glProgram.setFloatUniform("uContrast", contrast.coerceIn(-0.5f, 0.5f))
            glProgram.setFloatUniform("uWarmth", warmth.coerceIn(-0.5f, 0.5f))
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        var firstErr: Exception? = null
        try {
            super.release()
        } catch (e: Exception) {
            firstErr = e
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
            uniform int uLutId;
            uniform float uIntensity;
            uniform float uExposure;
            uniform float uContrast;
            uniform float uWarmth;
            varying vec2 vTexSamplingCoord;

            float s_curve(float x, float strength) {
              float cx = clamp(x, 0.0, 1.0);
              return clamp(cx + strength * (cx - 0.5) * cx * (1.0 - cx) * 4.0, 0.0, 1.0);
            }

            vec3 apply_sat(vec3 c, float factor) {
              float lum = dot(c, vec3(0.2126, 0.7152, 0.0722));
              return clamp(vec3(lum) + (c - vec3(lum)) * factor, 0.0, 1.0);
            }

            vec3 apply_lut(vec3 rgb, int id) {
              float r = rgb.r;
              float g = rgb.g;
              float b = rgb.b;
              float luma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
              vec3 outC = rgb;

              if (id == 1) {
                outC = vec3(clamp(r * 0.96 + 0.04, 0.0, 1.0), clamp(g * 0.98 + 0.045, 0.0, 1.0), clamp(b * 1.02 + 0.055, 0.0, 1.0));
                outC = apply_sat(outC, 0.90);
              } else if (id == 2) {
                outC = vec3(s_curve(r * 0.94 + 0.02, 0.15), s_curve(g * 1.01 + 0.02, 0.15), s_curve(b * 1.04 + 0.03, 0.12));
                outC = apply_sat(outC, 0.82);
              } else if (id == 3) {
                outC = vec3(clamp(r * 0.95 + 0.03, 0.0, 1.0), clamp(g * 0.99 + 0.035, 0.0, 1.0), clamp(b * 1.06 + 0.04, 0.0, 1.0));
                outC = apply_sat(outC, 0.88);
              } else if (id == 4) {
                outC = vec3(s_curve(r, 0.42), s_curve(g, 0.42), s_curve(b * 1.05, 0.38));
                outC = apply_sat(outC, 0.92);
              } else if (id == 5) {
                outC = vec3(s_curve(r * 1.02, 0.18), s_curve(g * 1.05, 0.18), s_curve(b * 1.08, 0.15));
                outC = apply_sat(outC, 1.18);
              } else if (id == 6) {
                outC = vec3(s_curve(r * 1.05 + 0.02, 0.16), s_curve(g * 1.01 + 0.015, 0.16), s_curve(b * 0.92 + 0.02, 0.14));
                outC = apply_sat(outC, 1.04);
              } else if (id == 7) {
                outC = vec3(s_curve(r * 0.98 + 0.01, 0.28), s_curve(g * 0.99 + 0.015, 0.28), s_curve(b * 0.96 + 0.02, 0.25));
                outC = apply_sat(outC, 0.78);
              } else if (id == 8) {
                outC = vec3(clamp(r * 1.04 + 0.045, 0.0, 1.0), clamp(g * 0.97 + 0.035, 0.0, 1.0), clamp(b * 0.85 + 0.04, 0.0, 1.0));
                outC = apply_sat(outC, 0.84);
              } else if (id == 9) {
                outC = vec3(s_curve(r * 1.08 + 0.02, 0.22), s_curve(g * 0.99 + 0.01, 0.22), s_curve(b * 0.84 + 0.01, 0.20));
                outC = apply_sat(outC, 1.08);
              } else if (id == 10) {
                float bw = s_curve(luma, 0.45);
                outC = vec3(bw, bw, bw);
              } else if (id == 11) {
                float shadow = clamp(1.0 - luma * 1.6, 0.0, 1.0);
                float high = clamp((luma - 0.35) * 1.5, 0.0, 1.0);
                outC = vec3(
                  s_curve(clamp(r - 0.06 * shadow + 0.08 * high, 0.0, 1.0), 0.30),
                  s_curve(clamp(g + 0.02 * shadow + 0.02 * high, 0.0, 1.0), 0.28),
                  s_curve(clamp(b + 0.09 * shadow - 0.07 * high, 0.0, 1.0), 0.30)
                );
                outC = apply_sat(outC, 1.06);
              } else if (id == 12) {
                outC = vec3(s_curve(r * 0.90 + 0.01, 0.30), s_curve(g * 0.98 + 0.015, 0.28), s_curve(b * 1.07 + 0.025, 0.28));
                outC = apply_sat(outC, 0.72);
              } else if (id == 13) {
                outC = vec3(s_curve(r * 1.07 + 0.02, 0.22), s_curve(g * 1.00 + 0.01, 0.20), s_curve(b * 0.86 + 0.01, 0.20));
                outC = apply_sat(outC, 0.95);
              } else if (id == 14) {
                float shadow = clamp(1.0 - luma * 1.5, 0.0, 1.0);
                outC = vec3(
                  s_curve(clamp(r + 0.06 * luma, 0.0, 1.0), 0.38),
                  s_curve(clamp(g * 0.93 + 0.03 * shadow, 0.0, 1.0), 0.36),
                  s_curve(clamp(b + 0.10 * shadow + 0.05 * luma, 0.0, 1.0), 0.38)
                );
                outC = apply_sat(outC, 1.24);
              } else if (id == 15) {
                outC = vec3(s_curve(clamp(r * 0.88, 0.0, 1.0), 0.35), s_curve(clamp(g * 0.90, 0.0, 1.0), 0.35), s_curve(clamp(b * 0.94 + 0.01, 0.0, 1.0), 0.35));
                outC = apply_sat(outC, 0.70);
              } else if (id == 16) {
                outC = vec3(s_curve(r * 1.06 + 0.025, 0.18), s_curve(g * 1.00 + 0.015, 0.18), s_curve(b * 0.88 + 0.015, 0.16));
                outC = apply_sat(outC, 1.05);
              } else if (id == 17) {
                outC = vec3(clamp(r * 1.03 + 0.045, 0.0, 1.0), clamp(g * 1.01 + 0.04, 0.0, 1.0), clamp(b * 0.98 + 0.045, 0.0, 1.0));
                outC = apply_sat(outC, 0.94);
              } else if (id == 18) {
                outC = vec3(s_curve(r * 1.07 + 0.015, 0.25), s_curve(g * 1.02 + 0.01, 0.25), s_curve(b * 0.98 + 0.01, 0.25));
                outC = apply_sat(outC, 1.22);
              } else if (id == 19) {
                outC = vec3(clamp(r * 1.03 + 0.025, 0.0, 1.0), clamp(g * 1.03 + 0.025, 0.0, 1.0), clamp(b * 1.03 + 0.025, 0.0, 1.0));
                outC = apply_sat(outC, 1.02);
              } else {
                outC = vec3(s_curve(r, 0.10), s_curve(g, 0.10), s_curve(b, 0.10));
                outC = apply_sat(outC, 1.03);
              }
              return clamp(outC, 0.0, 1.0);
            }

            void main() {
              vec4 src = texture2D(uTexSampler, vTexSamplingCoord);
              // Per-clip Exposure / Contrast / Warmth micro-grading BEFORE LUT
              vec3 adj = src.rgb * pow(2.0, uExposure);
              adj = (adj - 0.5) * (1.0 + uContrast) + 0.5;
              adj.r += uWarmth * 0.14;
              adj.b -= uWarmth * 0.14;
              adj = clamp(adj, 0.0, 1.0);

              vec3 lutC = apply_lut(adj, uLutId);
              vec3 graded = mix(adj, lutC, uIntensity);

              // Subtle cinema vignette
              vec2 centered = (vTexSamplingCoord - 0.5) * 2.0;
              float dist = length(centered);
              float vig = clamp(1.0 - dist * dist * 0.12, 0.80, 1.0);
              gl_FragColor = vec4(graded * vig, src.a);
            }
        """
    }
}

@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.simplecut.app.media

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import com.simplecut.core.Clip
import com.simplecut.core.Render
import com.simplecut.core.look

/**
 * Fades, transitions and trending effects in one shader, used by preview and export alike.
 * [localMs] maps a frame timestamp to the time since the clip started on the timeline.
 * [previous] is the last frame of the clip before, already at canvas size, for dissolves.
 */
class SceneEffect(
    private val clip: Clip,
    private val next: Clip?,
    private val first: Boolean,
    private val previous: Bitmap?,
    private val localMs: (Long) -> Long,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram = Program()

    private inner class Program : BaseGlShaderProgram(false, 1) {
        private val program: GlProgram
        private var previousTexture = -1
        private var width = 1
        private var height = 1

        init {
            try {
                program = GlProgram(VERTEX, FRAGMENT)
                previous?.let { previousTexture = GlUtil.createTexture(it) }
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
            program.setBufferAttribute(
                "aPosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
            )
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            width = inputWidth
            height = inputHeight
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val l = Render.look(clip, next, localMs(presentationTimeUs).coerceIn(0, clip.durationMs), first)
            try {
                program.use()
                program.setSamplerTexIdUniform("uTex", inputTexId, 0)
                program.setSamplerTexIdUniform("uPrev", if (previousTexture >= 0) previousTexture else inputTexId, 1)
                program.setFloatsUniform("uRes", floatArrayOf(width.toFloat(), height.toFloat()))
                program.setFloatsUniform("uShift", floatArrayOf(l.shiftX, l.shiftY))
                program.setFloatsUniform("uBlur", floatArrayOf(l.blurX, l.blurY))
                program.setFloatUniform("uZoom", l.zoom)
                program.setFloatUniform("uAngle", l.angle)
                program.setFloatUniform("uEdge", if (l.mirrorEdges) 1f else 0f)
                program.setFloatUniform("uRgb", l.rgb)
                program.setFloatUniform("uGlitch", l.glitch)
                program.setFloatUniform("uGrain", l.grain)
                program.setFloatUniform("uVignette", l.vignette)
                program.setFloatUniform("uScan", l.scanlines)
                program.setFloatUniform("uPixel", l.pixel)
                program.setFloatUniform("uMirror", if (l.mirror) 1f else 0f)
                program.setFloatUniform("uBlack", l.black)
                program.setFloatUniform("uWhite", l.white)
                program.setFloatUniform("uMix", if (previousTexture >= 0) l.previous else 0f)
                program.setFloatUniform("uTime", l.time % 10f)
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        override fun release() {
            super.release()
            try {
                program.delete()
                if (previousTexture >= 0) GlUtil.deleteTexture(previousTexture)
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
        }
    }

    private companion object {
        const val VERTEX = """
            attribute vec4 aPosition;
            varying vec2 vUv;
            void main() {
              gl_Position = aPosition;
              vUv = aPosition.xy * 0.5 + 0.5;
            }
        """
        const val FRAGMENT = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform sampler2D uTex;
            uniform sampler2D uPrev;
            uniform vec2 uRes, uShift, uBlur;
            uniform float uZoom, uAngle, uEdge, uRgb, uGlitch, uGrain, uVignette, uScan, uPixel, uMirror;
            uniform float uBlack, uWhite, uMix, uTime;
            varying vec2 vUv;

            float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }

            vec3 pick(vec2 uv) {
              if (uEdge < 0.5 && (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0)) return vec3(0.0);
              return texture2D(uTex, 1.0 - abs(mod(uv, 2.0) - 1.0)).rgb;
            }

            vec3 split(vec2 uv) {
              return vec3(pick(uv + vec2(uRgb, 0.0)).r, pick(uv).g, pick(uv - vec2(uRgb, 0.0)).b);
            }

            void main() {
              vec2 uv = vUv;
              if (uMirror > 0.5 && uv.x > 0.5) uv.x = 1.0 - uv.x;
              if (uPixel > 0.0) {
                vec2 cell = vec2(uPixel, uPixel * uRes.x / uRes.y);
                uv = (floor(uv / cell) + 0.5) * cell;
              }
              float n = hash(vec2(floor(uv.y * 24.0), floor(uTime * 12.0)));
              if (uGlitch > 0.0 && n > 0.7) uv.x += (n - 0.85) * 0.5 * uGlitch;

              float aspect = uRes.x / uRes.y;
              vec2 p = uv - 0.5;
              p.x *= aspect;
              p = vec2(p.x * cos(uAngle) - p.y * sin(uAngle), p.x * sin(uAngle) + p.y * cos(uAngle));
              p.x /= aspect;
              uv = p / uZoom + 0.5 - uShift;

              vec3 c = vec3(0.0);
              if (uBlur.x > 0.0 || uBlur.y > 0.0) {
                for (int i = -2; i <= 2; i++) {
                  for (int j = -2; j <= 2; j++) {
                    c += split(uv + vec2(float(i), float(j)) * uBlur * 0.5);
                  }
                }
                c /= 25.0;
              } else {
                c = split(uv);
              }
              c += (hash(vUv * uRes + uTime * 61.0) - 0.5) * uGrain;
              c *= 1.0 - uScan * 0.25 * step(0.5, fract(vUv.y * uRes.y / 4.0));
              c *= 1.0 - uVignette * smoothstep(0.3, 0.75, length(vUv - 0.5));
              // Bitmaps are stored top row first, video textures bottom row first.
              c = mix(c, texture2D(uPrev, vec2(vUv.x, 1.0 - vUv.y)).rgb, uMix);
              c = mix(c, vec3(0.0), uBlack);
              c = mix(c, vec3(1.0), uWhite);
              gl_FragColor = vec4(c, 1.0);
            }
        """
    }
}

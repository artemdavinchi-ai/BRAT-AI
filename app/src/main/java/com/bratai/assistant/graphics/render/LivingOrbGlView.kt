package com.bratai.assistant.graphics.render

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import com.bratai.assistant.graphics.core.AssistantVisualState
import com.bratai.assistant.graphics.core.GraphicsClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.exp

/**
 * First BRAT-owned optical-volume renderer.
 *
 * GLES2 is deliberately used as a broad baseline (minSdk 26). The renderer is isolated
 * from assistant logic and consumes only visual state/audio values. It renders a hollow,
 * deforming liquid shell with front-to-back volumetric integration, Fresnel response,
 * coherent highlights and a soft non-rectangular atmospheric field.
 */
internal class LivingOrbGlView(context: Context) : GLSurfaceView(context) {
    private val orbRenderer = OrbRenderer()

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        setRenderer(orbRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
        setBackgroundColor(android.graphics.Color.rgb(3, 6, 15))
        contentDescription = "BRAT Living Orb optical volume preview"
    }

    fun setVisualState(state: AssistantVisualState) {
        queueEvent { orbRenderer.setState(state) }
    }

    fun setAudioLevel(level: Float) {
        queueEvent { orbRenderer.setAudioLevel(level.coerceIn(0f, 1f)) }
    }

    private class OrbRenderer : Renderer {
        private var program = 0
        private var positionHandle = 0
        private var timeHandle = 0
        private var aspectHandle = 0
        private var audioHandle = 0
        private val stateHandles = IntArray(5)
        private var aspect = 1f
        private var audioLevel = 0f
        private val stateWeights = FloatArray(5).apply { this[0] = 1f }
        private val targetWeights = FloatArray(5).apply { this[0] = 1f }
        private val clock = GraphicsClock(maxDeltaSeconds = 0.05)
        private var clockStarted = false
        private var elapsedSeconds = 0f
        private val vertices: FloatBuffer = ByteBuffer
            .allocateDirect(QUAD.size * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(QUAD)
            .apply { position(0) }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0.012f, 0.018f, 0.038f, 1f)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
            timeHandle = GLES20.glGetUniformLocation(program, "uTime")
            aspectHandle = GLES20.glGetUniformLocation(program, "uAspect")
            audioHandle = GLES20.glGetUniformLocation(program, "uAudio")
            val names = arrayOf("uIdle", "uListening", "uProcessing", "uSpeaking", "uError")
            names.forEachIndexed { index, name ->
                stateHandles[index] = GLES20.glGetUniformLocation(program, name)
            }
            if (!clockStarted) {
                clock.start(System.nanoTime())
                clockStarted = true
            } else {
                clock.resume(System.nanoTime())
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
            aspect = width.toFloat() / height.coerceAtLeast(1)
        }

        override fun onDrawFrame(gl: GL10?) {
            val frame = clock.advance(System.nanoTime())
            elapsedSeconds = frame.elapsedSeconds.toFloat()
            val smoothing = (1f - exp((-frame.deltaSeconds / 0.38).toFloat())).coerceIn(0f, 1f)
            for (index in stateWeights.indices) {
                stateWeights[index] += (targetWeights[index] - stateWeights[index]) * smoothing
            }

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glUseProgram(program)
            vertices.position(0)
            GLES20.glEnableVertexAttribArray(positionHandle)
            GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, vertices)
            GLES20.glUniform1f(timeHandle, elapsedSeconds)
            GLES20.glUniform1f(aspectHandle, aspect)
            GLES20.glUniform1f(audioHandle, audioLevel)
            stateHandles.forEachIndexed { index, handle ->
                GLES20.glUniform1f(handle, stateWeights[index])
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(positionHandle)
        }

        fun setState(state: AssistantVisualState) {
            targetWeights.fill(0f)
            targetWeights[state.ordinal] = 1f
        }

        fun setAudioLevel(level: Float) {
            audioLevel = level
        }

        private fun createProgram(vertexSource: String, fragmentSource: String): Int {
            val vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
            val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
            val result = GLES20.glCreateProgram()
            GLES20.glAttachShader(result, vertex)
            GLES20.glAttachShader(result, fragment)
            GLES20.glLinkProgram(result)
            val status = IntArray(1)
            GLES20.glGetProgramiv(result, GLES20.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES20.glGetProgramInfoLog(result)
                GLES20.glDeleteProgram(result)
                error("Living Orb shader link failed: $log")
            }
            GLES20.glDeleteShader(vertex)
            GLES20.glDeleteShader(fragment)
            return result
        }

        private fun compileShader(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(shader)
                GLES20.glDeleteShader(shader)
                error("Living Orb shader compile failed: $log")
            }
            return shader
        }
    }

    private companion object {
        val QUAD = floatArrayOf(
            -1f, -1f, 1f, -1f,
            -1f, 1f, 1f, 1f
        )

        const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            varying vec2 vUv;
            void main() {
                vUv = aPosition * 0.5 + 0.5;
                gl_Position = vec4(aPosition, 0.0, 1.0);
            }
        """

        const val FRAGMENT_SHADER = """
            precision highp float;
            varying vec2 vUv;
            uniform float uTime;
            uniform float uAspect;
            uniform float uAudio;
            uniform float uIdle;
            uniform float uListening;
            uniform float uProcessing;
            uniform float uSpeaking;
            uniform float uError;

            const float PI = 3.14159265359;

            vec2 sphereHit(vec3 ro, vec3 rd, float radius) {
                float b = dot(ro, rd);
                float c = dot(ro, ro) - radius * radius;
                float h = b * b - c;
                if (h < 0.0) return vec2(1e4, -1e4);
                h = sqrt(h);
                return vec2(-b - h, -b + h);
            }

            float field(vec3 p, float t) {
                float a = sin(p.x * 3.2 + t * 0.31) * cos(p.y * 2.7 - t * 0.23);
                float b = sin(p.z * 3.7 - t * 0.19 + p.y * 1.4);
                float c = cos((p.x + p.z) * 2.1 + t * 0.13);
                return a * 0.48 + b * 0.34 + c * 0.18;
            }

            void main() {
                vec2 screen = (vUv - 0.5) * 2.0;
                screen.x *= uAspect;
                vec3 ro = vec3(0.0, 0.0, 3.15);
                vec3 rd = normalize(vec3(screen * 0.92, -2.35));

                float listen = uListening;
                float think = uProcessing;
                float speak = uSpeaking;
                float errorState = uError;
                float energy = listen * (0.10 + uAudio * 0.12) + think * 0.10 + speak * 0.08;
                float breathing = sin(uTime * 0.72) * 0.012 * uIdle;
                float radius = 0.91 + breathing + energy - errorState * 0.025;

                vec2 hit = sphereHit(ro, rd, radius + 0.16);
                float closest = length(ro - rd * max(dot(-ro, rd), 0.0));
                float haloDistance = max(closest - radius, 0.0);
                float halo = exp(-haloDistance * haloDistance * 18.0) * exp(-max(closest - radius, 0.0) * 2.2);
                float backgroundGlow = halo * (0.035 + 0.035 * think + 0.025 * speak);

                vec3 color = vec3(0.004, 0.009, 0.023);
                color += vec3(0.018, 0.105, 0.16) * backgroundGlow;
                float vignette = 1.0 - smoothstep(0.48, 1.42, length(screen));
                color *= 0.68 + 0.32 * vignette;

                if (hit.x < hit.y && hit.y > 0.0) {
                    float tNear = max(hit.x, 0.0);
                    float tFar = hit.y;
                    float stepSize = (tFar - tNear) / 58.0;
                    float transmittance = 1.0;
                    vec3 accumulated = vec3(0.0);
                    vec3 lightDir = normalize(vec3(-0.52, 0.68, 0.55));
                    vec3 viewDir = -rd;

                    for (int i = 0; i < 58; i++) {
                        float t = tNear + (float(i) + 0.5) * stepSize;
                        vec3 p = ro + rd * t;
                        float rawRadius = length(p);
                        float f = field(p, uTime * (0.72 + think * 0.62 + speak * 0.24));
                        float localRadius = rawRadius - f * (0.026 + 0.018 * listen + 0.012 * speak);

                        float outerSkin = 1.0 - smoothstep(0.006, 0.047, abs(localRadius - radius));
                        float innerMembrane = 1.0 - smoothstep(0.008, 0.042, abs(localRadius - 0.665));
                        float bodyBand = smoothstep(0.665, 0.735, localRadius) *
                                         (1.0 - smoothstep(0.865, 0.935, localRadius));
                        float flow = 0.5 + 0.5 * sin(p.x * 7.0 + p.y * 4.2 - uTime * 0.54 + f * 2.0);
                        float filaments = pow(max(0.0, flow), 9.0) * bodyBand;
                        float density = outerSkin * 0.50 + innerMembrane * 0.31 +
                                        bodyBand * (0.16 + 0.10 * flow + 0.12 * filaments);
                        density *= 1.0 + 0.20 * think + 0.15 * speak + 0.12 * listen;
                        density = max(density, 0.0);

                        vec3 normal = normalize(p + vec3(0.0001));
                        float fresnel = pow(1.0 - abs(dot(normal, viewDir)), 2.8);
                        float diffuse = 0.28 + 0.72 * max(dot(normal, lightDir), 0.0);
                        vec3 halfVector = normalize(lightDir + viewDir);
                        float broadSpec = pow(max(dot(normal, halfVector), 0.0), 8.0) * 0.58;
                        float sharpSpec = pow(max(dot(normal, halfVector), 0.0), 42.0) * 1.45;
                        float rim = pow(fresnel, 1.15);

                        vec3 deepBlue = vec3(0.008, 0.055, 0.13);
                        vec3 liquidBlue = vec3(0.018, 0.27, 0.43);
                        vec3 cyan = vec3(0.10, 0.78, 0.91);
                        vec3 pearl = vec3(0.68, 0.94, 1.0);
                        vec3 materialColor = mix(deepBlue, liquidBlue, 0.25 + 0.55 * flow);
                        materialColor = mix(materialColor, cyan, clamp(rim * 0.74 + filaments * 0.42, 0.0, 0.82));
                        materialColor *= diffuse;
                        materialColor += vec3(0.10, 0.38, 0.52) * broadSpec;
                        materialColor += pearl * sharpSpec * (0.42 + 0.58 * outerSkin);
                        materialColor += cyan * (0.14 * innerMembrane + 0.10 * filaments);

                        float cavityMask = 1.0 - smoothstep(0.54, 0.72, rawRadius);
                        float cavityGuard = 1.0 - cavityMask * 0.92;
                        float emission = (0.10 + 0.12 * think + 0.10 * speak + 0.06 * listen) *
                                         (0.35 + filaments * 0.65) * cavityGuard;
                        materialColor += vec3(0.025, 0.19, 0.28) * emission;

                        float alpha = 1.0 - exp(-density * stepSize * 2.35);
                        vec3 scattering = materialColor * (0.62 + 0.48 * fresnel);
                        accumulated += transmittance * scattering * alpha;
                        transmittance *= (1.0 - alpha);
                    }

                    float cavityBloomGuard = 1.0 - 0.82 * smoothstep(0.0, 0.68, length(screen));
                    vec3 optical = accumulated;
                    optical += vec3(0.035, 0.24, 0.34) * backgroundGlow * cavityBloomGuard * 0.34;
                    color += optical;
                }

                // Sparse, restrained internal glints; their motion shares the global clock.
                float glintA = pow(max(0.0, sin(screen.x * 17.0 + screen.y * 8.0 + uTime * 0.38)), 28.0);
                float glintB = pow(max(0.0, sin(screen.y * 19.0 - screen.x * 6.0 - uTime * 0.29)), 34.0);
                float glintMask = smoothstep(0.34, 0.82, length(screen));
                color += vec3(0.08, 0.42, 0.58) * (glintA + glintB) * glintMask * 0.035;

                if (errorState > 0.01) {
                    color = mix(color, color * vec3(1.18, 0.52, 0.48), errorState * 0.34);
                }
                gl_FragColor = vec4(color, 1.0);
            }
        """
    }
}

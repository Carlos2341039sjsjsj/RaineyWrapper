/*
 *     Copyright (C) 2019  Filippo Scognamiglio
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

#include <GLES2/gl2.h>
#include <EGL/egl.h>
#include <cstdlib>
#include <string>
#include <cmath>
#include <utility>
#include <sstream>
#include <optional>
#include <cstring>
#include <algorithm>

#include "log.h"

#include "video.h"
#include "renderers/es3/framebufferrenderer.h"
#include "renderers/es3/glstateguard.h"
#include "renderers/vulkan/vulkancontext.h"
#include "renderers/vulkan/vulkanrenderer.h"
#include "environment.h"
#include "renderers/es3/imagerendereres3.h"
#include "renderers/es2/imagerendereres2.h"

namespace libretrodroid {

static void printGLString(const char *name, GLenum s) {
    const char *v = (const char *) glGetString(s);
    LOGI("GL %s = %s\n", name, v);
}

GLuint loadShader(GLenum shaderType, const char* pSource) {
    GLuint shader = glCreateShader(shaderType);
    if (shader) {
        glShaderSource(shader, 1, &pSource, nullptr);
        glCompileShader(shader);
        GLint compiled = 0;
        glGetShaderiv(shader, GL_COMPILE_STATUS, &compiled);
        if (!compiled) {
            GLint infoLen = 0;
            glGetShaderiv(shader, GL_INFO_LOG_LENGTH, &infoLen);
            if (infoLen) {
                char* buf = (char*) malloc(infoLen);
                if (buf) {
                    glGetShaderInfoLog(shader, infoLen, nullptr, buf);
                    LOGE("Could not compile shader %d:\n%s\n",
                         shaderType, buf);
                    free(buf);
                }
                glDeleteShader(shader);
                shader = 0;
            }
        }
    }
    return shader;
}

GLuint createProgram(const char* pVertexSource, const char* pFragmentSource) {
    GLuint vertexShader = loadShader(GL_VERTEX_SHADER, pVertexSource);
    if (!vertexShader) {
        return 0;
    }

    GLuint pixelShader = loadShader(GL_FRAGMENT_SHADER, pFragmentSource);
    if (!pixelShader) {
        return 0;
    }

    GLuint program = glCreateProgram();
    if (program) {
        glAttachShader(program, vertexShader);
        glAttachShader(program, pixelShader);
        glLinkProgram(program);
        GLint linkStatus = GL_FALSE;
        glGetProgramiv(program, GL_LINK_STATUS, &linkStatus);
        if (linkStatus != GL_TRUE) {
            GLint bufLength = 0;
            glGetProgramiv(program, GL_INFO_LOG_LENGTH, &bufLength);
            if (bufLength) {
                char* buf = (char*) malloc(bufLength);
                if (buf) {
                    glGetProgramInfoLog(program, bufLength, nullptr, buf);
                    LOGE("Could not link program:\n%s\n", buf);
                    free(buf);
                }
            }
            glDeleteProgram(program);
            program = 0;
        }
    }
    return program;
}

// RaineyWrapper: "arriba + mini abajo" (DS/3DS). El nucleo dibuja las dos pantallas apiladas en un
// solo cuadro; aqui se muestra la mitad de arriba a pantalla completa y la de abajo chica en una esquina.
// RAINEY_MINI: 0 = apagado, 1 = DS, 2 = 3DS.
static int gMiniMode = 0;
static bool gMiniFill = false;
static bool gFill = false;  // RAINEY_FILL=1: la imagen llena toda la pantalla (estirada), sin franjas negras
static bool gMiniStretch = false;  // RAINEY_MINI_FILL=2: la imagen de arriba se estira hasta los bordes
static float gMiniW = 0.16f;  // ancho de la mini como fraccion del ancho de la pantalla
static int gMiniPos = 0;      // 0 arriba der., 1 arriba izq., 2 abajo der., 3 abajo izq.
static float gMiniX = -1.0f;  // posicion libre (izquierda, 0..1 del ancho); -1 = usar esquina
static float gMiniY = -1.0f;  // posicion libre (arriba, 0..1 del alto)

static void readMiniMode() {
    const char *e = getenv("RAINEY_MINI");
    gMiniMode = (e != nullptr && e[0] >= '0' && e[0] <= '2') ? (e[0] - '0') : 0;
    const char *f = getenv("RAINEY_MINI_FILL");
    gMiniFill = f != nullptr && f[0] == '1';
    gMiniStretch = f != nullptr && f[0] == '2';
    const char *fl = getenv("RAINEY_FILL");
    gFill = fl != nullptr && fl[0] == '1';
    const char *mw = getenv("RAINEY_MINI_W");
    if (mw != nullptr) {
        float mv = (float) atof(mw);
        if (mv >= 0.08f && mv <= 0.60f) gMiniW = mv;
    }
    const char *mp = getenv("RAINEY_MINI_POS");
    gMiniPos = (mp != nullptr && mp[0] >= '0' && mp[0] <= '3') ? (mp[0] - '0') : 0;
    const char *mx = getenv("RAINEY_MINI_X");
    const char *my = getenv("RAINEY_MINI_Y");
    gMiniX = mx != nullptr ? (float) atof(mx) : -1.0f;
    gMiniY = my != nullptr ? (float) atof(my) : -1.0f;
}

// La imagen principal ocupa toda la pantalla (sin franjas), estirada.
[[maybe_unused]] static void stretchQuad(float *v) {
    float minX = 1e9f, maxX = -1e9f, minY = 1e9f, maxY = -1e9f;
    for (int i = 0; i < 6; ++i) {
        minX = std::min(minX, v[2 * i]);
        maxX = std::max(maxX, v[2 * i]);
        minY = std::min(minY, v[2 * i + 1]);
        maxY = std::max(maxY, v[2 * i + 1]);
    }
    float mx = (minX + maxX) * 0.5f;
    float my = (minY + maxY) * 0.5f;
    for (int i = 0; i < 6; ++i) {
        v[2 * i] = v[2 * i] <= mx ? -1.0f : 1.0f;
        v[2 * i + 1] = v[2 * i + 1] <= my ? -1.0f : 1.0f;
    }
}

/**
 * v: 6 vertices (x,y) de pantalla del dibujo principal; c: sus 6 coordenadas de textura (x,y).
 * Deja en c solo la mitad de arriba del cuadro y rellena mv/mt con el cuadrito de la mitad de abajo.
 * Funciona sin saber hacia donde esta invertida la textura: usa las esquinas de pantalla como guia.
 */
static bool buildMini(const float *v, float *c, float *mt, float *mv, float *e, float sw, float sh, int mode) {
    float maxY = -1e9f, minY = 1e9f, minX = 1e9f, maxX = -1e9f;
    for (int i = 0; i < 6; ++i) {
        maxX = std::max(maxX, v[2 * i]);
        minX = std::min(minX, v[2 * i]);
        maxY = std::max(maxY, v[2 * i + 1]);
        minY = std::min(minY, v[2 * i + 1]);
    }
    if (maxY - minY < 1e-6f || maxX - minX < 1e-6f || sw < 1.0f || sh < 1.0f) return false;
    float cyTop = 0, cyBot = 0, cxL = 0, cxR = 0;
    for (int i = 0; i < 6; ++i) {
        if (std::fabs(v[2 * i + 1] - maxY) < 1e-6f) cyTop = c[2 * i + 1];
        if (std::fabs(v[2 * i + 1] - minY) < 1e-6f) cyBot = c[2 * i + 1];
        if (std::fabs(v[2 * i] - minX) < 1e-6f) cxL = c[2 * i];
        if (std::fabs(v[2 * i] - maxX) < 1e-6f) cxR = c[2 * i];
    }
    float cyMid = cyTop + (cyBot - cyTop) * 0.5f;
    e[0] = minX; e[1] = maxX; e[2] = maxY; e[3] = minY; e[4] = cxL; e[5] = cxR; e[6] = cyTop; e[7] = cyMid;
    for (int i = 0; i < 6; ++i) c[2 * i + 1] = cyTop + (c[2 * i + 1] - cyTop) * 0.5f;

    // La pantalla de abajo del 3DS (320 de 400 de ancho) va centrada en su mitad.
    float m0 = mode == 2 ? 0.1f : 0.0f;
    float m1 = mode == 2 ? 0.9f : 1.0f;
    float tx0 = cxL + (cxR - cxL) * m0;
    float tx1 = cxL + (cxR - cxL) * m1;

    // Esquina elegida, pegada al borde como en el port; ancho configurable, proporcion 4:3.
    float w = gMiniW * 2.0f;
    float pxW = gMiniW * sw;
    float h = 2.0f * (pxW * 3.0f / 4.0f) / sh;
    bool right = gMiniPos == 0 || gMiniPos == 2;
    bool top = gMiniPos == 0 || gMiniPos == 1;
    float xL = right ? 1.0f - w : -1.0f;
    float yT = top ? 1.0f : -1.0f + h;
    if (gMiniX >= 0.0f && gMiniY >= 0.0f) {
        xL = -1.0f + 2.0f * gMiniX;
        yT = 1.0f - 2.0f * gMiniY;
        if (xL > 1.0f - w) xL = 1.0f - w;
        if (yT < -1.0f + h) yT = -1.0f + h;
    }
    float xR = xL + w;
    float yB = yT - h;

    const float vv[12] = {xL, yT, xR, yT, xL, yB, xR, yT, xR, yB, xL, yB};
    const float tt[12] = {tx0, cyMid, tx1, cyMid, tx0, cyBot, tx1, cyMid, tx1, cyBot, tx0, cyBot};
    std::memcpy(mv, vv, sizeof(vv));
    std::memcpy(mt, tt, sizeof(tt));
    return true;
}

void Video::updateProgram() {
    if (loadedShaderType.has_value() && loadedShaderType.value() == requestedShaderConfig) {
        return;
    }

    loadedShaderType = requestedShaderConfig;

    auto shaders = ShaderManager::getShader(requestedShaderConfig);

    shadersChain = {};

    std::for_each(shaders.passes.begin(), shaders.passes.end(), [&](const auto& item){
        auto shader = ShaderChainEntry { };

        shader.gProgram = createProgram(item.vertex.data(), item.fragment.data());
        if (!shader.gProgram) {
            LOGE("Could not create gl program.");
            throw std::runtime_error("Cannot create gl program");
        }

        shader.gvPositionHandle = glGetAttribLocation(shader.gProgram, "vPosition");

        shader.gvCoordinateHandle = glGetAttribLocation(shader.gProgram, "vCoordinate");

        shader.gTextureHandle = glGetUniformLocation(shader.gProgram, "texture");

        shader.gPreviousPassTextureHandle = glGetUniformLocation(shader.gProgram, "previousPass");

        shader.gTextureSizeHandle = glGetUniformLocation(shader.gProgram, "textureSize");

        shader.gScreenDensityHandle = glGetUniformLocation(shader.gProgram, "screenDensity");

        shadersChain.push_back(shader);
    });

    renderer->setShaders(shaders);
}

void Video::renderFrame() {
    if (skipDuplicateFrames && !isDirty) return;
    isDirty = false;

    // RaineyWrapper: for hardware cores this runs inside retro_run(); keep the core's GL state intact.
    std::optional<GLStateGuard> guard;
    if (hardwareAccelerated) guard.emplace();

    glDisable(GL_DEPTH_TEST);

    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glClearColor(0.0F, 0.0F, 0.0F, 1.0F);
    glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);

    if (immersiveModeEnabled) {
        immersiveMode.renderBackground(
            videoLayout.getScreenWidth(),
            videoLayout.getScreenHeight(),
            videoLayout.getBackgroundVertices(),
            videoLayout.getRelativeForegroundBounds(),
            videoLayout.getFramebufferVertices().data(),
            renderer->getTexture()
        );
    }

    updateProgram();
    for (int i = 0; i < shadersChain.size(); ++i) {
        auto shader = shadersChain[i];
        auto passData = renderer->getPassData(i);
        auto isLastPass = i == shadersChain.size() - 1;

        glBindFramebuffer(GL_FRAMEBUFFER, passData.framebuffer.value_or(0));

        glViewport(
            0,
            0,
            passData.width.value_or(videoLayout.getScreenWidth()),
            passData.height.value_or(videoLayout.getScreenHeight())
        );

        glUseProgram(shader.gProgram);

        auto vertices = isLastPass ? videoLayout.getForegroundVertices() : videoLayout.getFramebufferVertices();
        glVertexAttribPointer(shader.gvPositionHandle, 2, GL_FLOAT, GL_FALSE, 0, vertices.data());
        glEnableVertexAttribArray(shader.gvPositionHandle);

        auto coordinates = videoLayout.getTextureCoordinates();
        // RaineyWrapper: hardware cores fill only part of the framebuffer; sample just that part.
        auto used = renderer->getUsedFraction();
        float miniTc[12];
        float miniV[12];
        float miniE[8] = {0, 0, 0, 0, 0, 0, 0, 0};
        bool drawMini = false;
        if (isLastPass && gMiniMode != 0 && vertices.size() >= 12 && coordinates.size() >= 12) {
            drawMini = buildMini(
                vertices.data(), coordinates.data(), miniTc, miniV, miniE,
                (float) videoLayout.getScreenWidth(), (float) videoLayout.getScreenHeight(), gMiniMode
            );
            if (drawMini && gMiniStretch) stretchQuad(vertices.data());
        }
        if (isLastPass && gFill && gMiniMode == 0 && vertices.size() >= 12) stretchQuad(vertices.data());
        for (size_t c = 0; c + 1 < coordinates.size(); c += 2) {
            coordinates[c] *= used.first;
            coordinates[c + 1] *= used.second;
        }
        if (drawMini) {
            for (int c = 0; c < 12; c += 2) {
                miniTc[c] *= used.first;
                miniTc[c + 1] *= used.second;
            }
        }
        glVertexAttribPointer(shader.gvCoordinateHandle, 2, GL_FLOAT, GL_FALSE, 0, coordinates.data());
        glEnableVertexAttribArray(shader.gvCoordinateHandle);

        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, renderer->getTexture());
        glUniform1i(shader.gTextureHandle, 0);

        if (shader.gPreviousPassTextureHandle != -1 && passData.texture.has_value()) {
            glActiveTexture(GL_TEXTURE0 + 1);
            glBindTexture(GL_TEXTURE_2D, passData.texture.value());
            glUniform1i(shader.gPreviousPassTextureHandle, 1);
        }

        glUniform2f(shader.gTextureSizeHandle, getTextureWidth(), getTextureHeight());

        glUniform1f(shader.gScreenDensityHandle, getScreenDensity());

        glDrawArrays(GL_TRIANGLES, 0, 6);

        if (drawMini && gMiniFill) {
            // Costados: una columna del borde de la imagen repetida hasta el borde de la pantalla.
            float uL = miniE[4] * used.first, uR = miniE[5] * used.first;
            float spanU = (miniE[5] - miniE[4]) * used.first;
            float spanX = miniE[1] - miniE[0];
            // Los costados muestran la imagen como en un espejo y mas oscura (se ve como un fondo, sin rayas).
            glEnable(GL_BLEND);
            glBlendColor(0.45f, 0.45f, 0.45f, 1.0f);
            glBlendFunc(GL_CONSTANT_COLOR, GL_ZERO);
            float vT = miniE[6] * used.second, vB = miniE[7] * used.second;
            for (int side = 0; side < 2; ++side) {
                float x0 = side == 0 ? -1.0f : miniE[1];
                float x1 = side == 0 ? miniE[0] : 1.0f;
                if (x1 - x0 < 0.002f) continue;
                float wU = spanX > 1e-6f ? (x1 - x0) / spanX * spanU : 0.0f;
                float uA = side == 0 ? uL + wU : uR;
                float uB = side == 0 ? uL : uR - wU;
                const float sp[12] = {x0, miniE[2], x1, miniE[2], x0, miniE[3], x1, miniE[2], x1, miniE[3], x0, miniE[3]};
                const float st[12] = {uA, vT, uB, vT, uA, vB, uB, vT, uB, vB, uA, vB};
                glVertexAttribPointer(shader.gvPositionHandle, 2, GL_FLOAT, GL_FALSE, 0, sp);
                glVertexAttribPointer(shader.gvCoordinateHandle, 2, GL_FLOAT, GL_FALSE, 0, st);
                glDrawArrays(GL_TRIANGLES, 0, 6);
            }
            glDisable(GL_BLEND);
        }

        if (drawMini) {
            glVertexAttribPointer(shader.gvPositionHandle, 2, GL_FLOAT, GL_FALSE, 0, miniV);
            glVertexAttribPointer(shader.gvCoordinateHandle, 2, GL_FLOAT, GL_FALSE, 0, miniTc);
            glDrawArrays(GL_TRIANGLES, 0, 6);
        }

        glDisableVertexAttribArray(shader.gvPositionHandle);
        glDisableVertexAttribArray(shader.gvCoordinateHandle);

        if (shader.gPreviousPassTextureHandle != -1 && passData.texture.has_value()) {
            glActiveTexture(GL_TEXTURE0 + 1);
            glBindTexture(GL_TEXTURE_2D, 0);
        }
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, 0);

        glUseProgram(0);
    }
}

float Video::getScreenDensity() {
    return std::min(videoLayout.getScreenWidth() / getTextureWidth(), videoLayout.getScreenHeight() / getTextureHeight());
}

float Video::getTextureWidth() {
    return renderer->lastFrameSize.first;
}

float Video::getTextureHeight() {
    return renderer->lastFrameSize.second;
}

void Video::onNewFrame(const void *data, unsigned width, unsigned height, size_t pitch) {
    if (data != nullptr) {
        // RaineyWrapper: may recreate framebuffers mid-retro_run(); see GLStateGuard.
        std::optional<GLStateGuard> guard;
        if (hardwareAccelerated) guard.emplace();
        renderer->onNewFrame(data, width, height, pitch);
        isDirty = true;
    }
}

void Video::updateScreenSize(unsigned width, unsigned height) {
    videoLayout.updateScreenSize(width, height);
}

void Video::updateViewportSize(Rect viewportRect) {
    videoLayout.updateViewportSize(viewportRect);
}

void Video::updateViewportAlignment(unsigned int viewportAlignment) {
    videoLayout.updateViewportAlignment(viewportAlignment);
}

void Video::updateRendererSize(unsigned int width, unsigned int height) {
    LOGD("Updating renderer size: %d x %d", width, height);
    renderer->updateRenderedResolution(width, height);
}

void Video::updateRotation(float rotation) {
    videoLayout.updateRotation(rotation);
}

Video::Video(
    RenderingOptions renderingOptions,
    ShaderManager::Config shaderConfig,
    bool bottomLeftOrigin,
    float rotation,
    bool skipDuplicateFrames,
    bool immersiveModeEnabled,
    Rect viewportRect,
    ImmersiveMode::Config immersiveModeConfig,
    unsigned int viewportAlignment
) :
    requestedShaderConfig(std::move(shaderConfig)),
    skipDuplicateFrames(skipDuplicateFrames),
    immersiveModeEnabled(immersiveModeEnabled),
    immersiveMode(immersiveModeConfig),
    videoLayout(bottomLeftOrigin, rotation, viewportRect, viewportAlignment) {

    readMiniMode();
    printGLString("Version", GL_VERSION);
    printGLString("Vendor", GL_VENDOR);
    printGLString("Renderer", GL_RENDERER);
    printGLString("Extensions", GL_EXTENSIONS);
    initializeGLESLogCallbackIfNeeded();

    LOGI("Initializing graphics");

    glViewport(0, 0, videoLayout.getScreenWidth(), videoLayout.getScreenHeight());

    glUseProgram(0);

    initializeRenderer(renderingOptions);
}

void Video::updateShaderType(ShaderManager::Config shaderConfig) {
    requestedShaderConfig = std::move(shaderConfig);
}

void Video::initializeRenderer(RenderingOptions renderingOptions) {
    auto shaders = ShaderManager::getShader(requestedShaderConfig);

    hardwareAccelerated = renderingOptions.hardwareAccelerated;
    if (renderingOptions.vulkan) {
        // RaineyWrapper: the device must exist before the core's context_reset.
        VulkanContext::getInstance().initialize(Environment::getInstance().getVulkanNegotiation());
        renderer = new VulkanRenderer(renderingOptions.width, renderingOptions.height, std::move(shaders));
    } else if (renderingOptions.hardwareAccelerated) {
        renderer = new FramebufferRenderer(
            renderingOptions.width,
            renderingOptions.height,
            renderingOptions.useDepth,
            renderingOptions.useStencil,
            std::move(shaders)
        );
    } else {
        if (renderingOptions.openglESVersion >= 3) {
            renderer = new ImageRendererES3();
        } else {
            renderer = new ImageRendererES2();
        }
    }

    renderer->setPixelFormat(renderingOptions.pixelFormat);
    updateProgram();
}

void Video::updateAspectRatio(float aspectRatio) {
    // Con la mini pantalla, el dibujo principal es solo la pantalla de arriba (DS 4:3, 3DS 5:3).
    if (gMiniMode == 1) aspectRatio = 4.0f / 3.0f;
    else if (gMiniMode == 2) aspectRatio = 5.0f / 3.0f;
    videoLayout.updateAspectRatio(aspectRatio);
}

} //namespace libretrodroid

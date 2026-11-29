/*
 * RaineyWrapper: estiramiento de audio que conserva el tono (WSOLA).
 * Cuando el emulador va mas lento que el tiempo real, el audio se alarga en el tiempo pero las voces
 * y la musica mantienen su altura. Sin dependencias de Oboe: se puede probar por separado.
 */
#ifndef LIBRETRODROID_WSOLA_H
#define LIBRETRODROID_WSOLA_H

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <vector>

namespace libretrodroid {

class Stretcher {
public:
    Stretcher(int inRate, int outRate) : step(static_cast<double>(inRate) / outRate) {
        hs = std::max(64, static_cast<int>(std::lround(outRate * 0.010)));  // bloque de ~10 ms
        delta = std::max(16, static_cast<int>(std::lround(outRate * 0.004)));  // busca +-4 ms
        win.resize(2 * hs);
        for (int i = 0; i < 2 * hs; i++) {
            win[i] = static_cast<float>(0.5 - 0.5 * std::cos(2.0 * M_PI * i / (2.0 * hs)));
        }
        tail.assign(hs * 2, 0.0f);
        natMono.assign(hs, 0.0f);
        inTmp.assign(kChunk * 2, 0);
        x.reserve((2 * hs + 2 * delta + 8192 + kChunk * 4) * 2);
        src.reserve((kChunk * 4 + 16) * 2);
        outq.reserve((hs * 8 + 16384) * 2);
        reset();
    }

    int blockFrames() const { return hs; }

    void reset() {
        x.clear();
        src.assign(2, 0.0f);  // un cuadro de silencio al inicio para poder interpolar
        srcPos = 1.0;
        p = 0.0;
        prevC = -1;
        haveTail = false;
        outq.clear();
        outPos = 0;
    }

    // pull(int16_t *dst, int maxFrames) -> cuadros estereo entregados; ratio() -> velocidad de lectura (1.0 = normal)
    template<class Pull, class Ratio>
    void process(Pull &pull, Ratio &ratio, int16_t *out, int frames) {
        int guard = 0;
        while (static_cast<int>(outq.size() / 2) - outPos < frames && guard++ < 64) {
            synthesizeBlock(pull, ratio);
        }
        int avail = static_cast<int>(outq.size() / 2) - outPos;
        int n = std::min(avail, frames);
        for (int i = 0; i < n * 2; i++) {
            float v = outq[outPos * 2 + i];
            out[i] = static_cast<int16_t>(std::max(-32768.0f, std::min(32767.0f, v)));
        }
        for (int i = n * 2; i < frames * 2; i++) out[i] = 0;
        outPos += n;
        if (outPos > 8192) {
            outq.erase(outq.begin(), outq.begin() + outPos * 2);
            outPos = 0;
        }
    }

private:
    static constexpr int kChunk = 256;

    double step;
    int hs = 480;
    int delta = 192;
    std::vector<float> win, tail, natMono, x, src, outq;
    std::vector<int16_t> inTmp;
    double srcPos = 1.0;
    double p = 0.0;
    int prevC = -1;
    bool haveTail = false;
    int outPos = 0;

    static float catmull(float p0, float p1, float p2, float p3, float t) {
        return 0.5f * ((2.0f * p1) + (-p0 + p2) * t + (2.0f * p0 - 5.0f * p1 + 4.0f * p2 - p3) * t * t +
                       (-p0 + 3.0f * p1 - 3.0f * p2 + p3) * t * t * t);
    }

    int xFrames() const { return static_cast<int>(x.size() / 2); }

    // Convierte lo que entrega el emulador a la frecuencia de salida (tono fijo) y lo agrega a x.
    void appendInput(int frames) {
        for (int i = 0; i < frames * 2; i++) src.push_back(inTmp[i]);
        int srcFrames = static_cast<int>(src.size() / 2);
        while (srcPos + 2.0 < srcFrames) {
            int i1 = static_cast<int>(srcPos);
            float t = static_cast<float>(srcPos - i1);
            for (int ch = 0; ch < 2; ch++) {
                x.push_back(catmull(src[(i1 - 1) * 2 + ch], src[i1 * 2 + ch], src[(i1 + 1) * 2 + ch],
                                    src[(i1 + 2) * 2 + ch], t));
            }
            srcPos += step;
        }
        int drop = static_cast<int>(srcPos) - 1;
        if (drop > 0) {
            src.erase(src.begin(), src.begin() + drop * 2);
            srcPos -= drop;
        }
    }

    template<class Pull>
    void fillX(Pull &pull, int need) {
        int guard = 0;
        while (xFrames() < need && guard++ < 64) {
            int n = pull(inTmp.data(), kChunk);
            if (n <= 0) break;
            appendInput(n);
        }
    }

    template<class Pull, class Ratio>
    void synthesizeBlock(Pull &pull, Ratio &ratio) {
        double r = std::max(0.25, std::min(1.3, static_cast<double>(ratio())));
        double ha = hs * r;
        int t = static_cast<int>(std::lround(p));
        int need = t + delta + 2 * hs + 4;
        fillX(pull, need);
        if (xFrames() < need) {
            // Sin audio suficiente del emulador: silencio (y se reinicia el empalme).
            outq.insert(outq.end(), static_cast<size_t>(hs) * 2, 0.0f);
            haveTail = false;
            prevC = -1;
            return;
        }

        int c = std::max(0, t);
        if (prevC >= 0 && haveTail) {
            // Busca el tramo que mejor continua al anterior (correlacion normalizada, en mono).
            int natStart = prevC + hs;
            for (int i = 0; i < hs; i += 2) natMono[i] = x[(natStart + i) * 2] + x[(natStart + i) * 2 + 1];
            double best = -1e30;
            int lo = std::max(0, t - delta);
            int hi = t + delta;
            for (int cand = lo; cand <= hi; cand += 2) {
                double dot = 0.0, e = 1e-9;
                for (int i = 0; i < hs; i += 2) {
                    double v = x[(cand + i) * 2] + x[(cand + i) * 2 + 1];
                    dot += v * natMono[i];
                    e += v * v;
                }
                double score = dot / std::sqrt(e);
                if (score > best) {
                    best = score;
                    c = cand;
                }
            }
        }

        // Superposicion con ventana (Hann): la suma de dos mitades consecutivas da 1.
        size_t base = outq.size();
        outq.resize(base + static_cast<size_t>(hs) * 2);
        for (int i = 0; i < hs; i++) {
            for (int ch = 0; ch < 2; ch++) {
                float v = x[(c + i) * 2 + ch] * win[i];
                if (haveTail) v += tail[i * 2 + ch];
                outq[base + i * 2 + ch] = v;
            }
        }
        for (int i = 0; i < hs; i++) {
            for (int ch = 0; ch < 2; ch++) tail[i * 2 + ch] = x[(c + hs + i) * 2 + ch] * win[hs + i];
        }
        prevC = c;
        haveTail = true;
        p += ha;

        int keepFrom = std::min(c + hs, static_cast<int>(p) - delta) - 2;
        if (keepFrom > 4096) {
            x.erase(x.begin(), x.begin() + keepFrom * 2);
            p -= keepFrom;
            prevC -= keepFrom;
        }
    }
};

} // namespace libretrodroid

#endif // LIBRETRODROID_WSOLA_H

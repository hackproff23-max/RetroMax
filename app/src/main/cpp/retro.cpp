// RetroMax - frontend libretro minimo (GBA, SNES, Mega Drive, N64)
#include <jni.h>
#include <dlfcn.h>
#include <android/log.h>
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <stdint.h>
#include <stdio.h>
#include <stdarg.h>
#include <string.h>
#include <string>
#include <vector>
#include <mutex>

#define TAG "RetroMax"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

// ---------- tipos libretro (subconjunto) ----------
struct retro_system_info { const char *library_name, *library_version, *valid_extensions; bool need_fullpath, block_extract; };
struct retro_game_geometry { unsigned base_width, base_height, max_width, max_height; float aspect_ratio; };
struct retro_system_timing { double fps, sample_rate; };
struct retro_system_av_info { retro_game_geometry geometry; retro_system_timing timing; };
struct retro_game_info { const char *path; const void *data; size_t size; const char *meta; };
struct retro_variable { const char *key, *value; };
typedef void (*retro_hw_context_reset_t)(void);
typedef uintptr_t (*retro_hw_get_current_framebuffer_t)(void);
typedef void (*retro_proc_address_t)(void);
typedef retro_proc_address_t (*retro_hw_get_proc_address_t)(const char*);
struct retro_hw_render_callback {
    unsigned context_type;
    retro_hw_context_reset_t context_reset;
    retro_hw_get_current_framebuffer_t get_current_framebuffer;
    retro_hw_get_proc_address_t get_proc_address;
    bool depth, stencil, bottom_left_origin;
    unsigned version_major, version_minor;
    bool cache_context;
    retro_hw_context_reset_t context_destroy;
    bool debug_context;
};
typedef void (*retro_log_printf_t)(int level, const char *fmt, ...);
struct retro_log_callback { retro_log_printf_t log; };

typedef bool (*env_t)(unsigned, void*);
typedef void (*video_t)(const void*, unsigned, unsigned, size_t);
typedef void (*audio_t)(int16_t, int16_t);
typedef size_t (*audio_batch_t)(const int16_t*, size_t);
typedef void (*poll_t)(void);
typedef int16_t (*input_t)(unsigned, unsigned, unsigned, unsigned);

// ---------- estado ----------
static void* g_lib = nullptr;
static void (*r_set_env)(env_t);
static void (*r_set_video)(video_t);
static void (*r_set_audio)(audio_t);
static void (*r_set_audio_batch)(audio_batch_t);
static void (*r_set_poll)(poll_t);
static void (*r_set_input)(input_t);
static void (*r_init)(void);
static void (*r_deinit)(void);
static void (*r_get_info)(retro_system_info*);
static void (*r_get_av)(retro_system_av_info*);
static bool (*r_load)(const retro_game_info*);
static void (*r_unload)(void);
static void (*r_run)(void);
static void* (*r_mem_data)(unsigned);
static size_t (*r_mem_size)(unsigned);

static bool g_loaded = false, g_hw = false, g_have = false, g_hwframe = false, g_es3 = false;
static int g_fmt = 0;  // 0=0RGB1555 1=XRGB8888 2=RGB565
static std::string g_sys, g_save, g_srm;
static retro_system_av_info g_av;
static retro_hw_render_callback g_hwcb;
static unsigned g_w = 0, g_h = 0, g_fboW = 0, g_fboH = 0;
static std::vector<uint32_t> g_pix;
static volatile int g_mask = 0, g_lx = 0, g_ly = 0, g_rx = 0, g_ry = 0;
static GLuint g_prog = 0, g_vbo = 0, g_tex = 0, g_fbo = 0, g_fbotex = 0, g_rbo = 0;

// audio
static const size_t RING = 1 << 16;
static std::mutex g_amx;
static std::vector<int16_t> g_ring(RING);
static size_t g_rd = 0, g_wr = 0;

static std::string g_logPath;
static int g_logLines = 0, g_fc = 0;
static void stage(const char* fmt, ...) {
    char buf[600];
    va_list a; va_start(a, fmt); vsnprintf(buf, sizeof(buf), fmt, a); va_end(a);
    LOGI("%s", buf);
    bool always = strncmp(buf, "FIM", 3) == 0 || strncmp(buf, "PAUSA", 5) == 0;
    if (g_logPath.empty() || (g_logLines > 120 && !always)) return;
    FILE* f = fopen(g_logPath.c_str(), "a");
    if (!f) return;
    fprintf(f, "%s\n", buf);
    fclose(f);
    g_logLines++;
}

template <class T> static bool sym(T& f, const char* n) {
    f = (T)dlsym(g_lib, n);
    if (!f) stage("ERRO simbolo ausente: %s", n);
    return f != nullptr;
}

// ---------- callbacks do core ----------
static void core_log(int level, const char* fmt, ...) {
    char buf[500];
    va_list a; va_start(a, fmt);
    vsnprintf(buf, sizeof(buf), fmt, a);
    va_end(a);
    __android_log_print(ANDROID_LOG_INFO, "core", "%s", buf);
    if (level >= 2) {
        size_t n = strlen(buf);
        while (n && (buf[n - 1] == '\n' || buf[n - 1] == '\r')) buf[--n] = 0;
        stage("core[%d]: %s", level, buf);
    }
}
static uintptr_t hw_fbo(void) { return g_fbo; }
static retro_proc_address_t hw_proc(const char* n) {
    void* p = (void*)eglGetProcAddress(n);
    if (!p) p = dlsym(RTLD_DEFAULT, n);
    return (retro_proc_address_t)p;
}

static bool env_cb(unsigned cmd, void* data) {
    switch (cmd & 0xFFFF) {
        case 3:  *(bool*)data = true; return true;                       // GET_CAN_DUPE
        case 6:  return true;                                            // SET_MESSAGE
        case 9:  *(const char**)data = g_sys.c_str(); return true;       // SYSTEM_DIRECTORY
        case 30: *(const char**)data = g_sys.c_str(); return true;       // CORE_ASSETS_DIRECTORY
        case 31: *(const char**)data = g_save.c_str(); return true;      // SAVE_DIRECTORY
        case 10: { int f = *(int*)data; if (f > 2) return false; g_fmt = f; return true; } // PIXEL_FORMAT
        case 14: {                                                       // SET_HW_RENDER
            retro_hw_render_callback* h = (retro_hw_render_callback*)data;
            if (h->context_type != 2 && h->context_type != 4 && h->context_type != 5) return false;
            g_hwcb = *h;
            h->get_current_framebuffer = hw_fbo;
            h->get_proc_address = hw_proc;
            g_hw = true;
            return true;
        }
        case 15: ((retro_variable*)data)->value = nullptr; return false; // GET_VARIABLE (usa padroes)
        case 17: *(bool*)data = false; return true;                      // GET_VARIABLE_UPDATE
        case 18: return true;                                            // SUPPORT_NO_GAME
        case 27: ((retro_log_callback*)data)->log = core_log; return true;
        case 32: g_av = *(retro_system_av_info*)data; return true;       // SET_SYSTEM_AV_INFO
        case 37: g_av.geometry = *(retro_game_geometry*)data; return true; // SET_GEOMETRY
        case 47: *(int*)data = 3; return true;                           // GET_AUDIO_VIDEO_ENABLE
        case 60: return true;                                            // SET_MESSAGE_EXT
        default: return false;
    }
}

static void video_cb(const void* data, unsigned w, unsigned h, size_t pitch) {
    if (!data) return;
    g_w = w; g_h = h;
    if (data == (const void*)(intptr_t)-1) { g_hwframe = true; g_have = true; return; }
    g_hwframe = false;
    g_pix.resize((size_t)w * h);
    const uint8_t* src = (const uint8_t*)data;
    for (unsigned y = 0; y < h; y++) {
        uint32_t* dst = &g_pix[(size_t)y * w];
        const uint8_t* row = src + (size_t)y * pitch;
        if (g_fmt == 1) {
            const uint32_t* s = (const uint32_t*)row;
            for (unsigned x = 0; x < w; x++) { uint32_t p = s[x]; dst[x] = 0xFF000000u | ((p & 0xFF) << 16) | (p & 0xFF00) | ((p >> 16) & 0xFF); }
        } else if (g_fmt == 2) {
            const uint16_t* s = (const uint16_t*)row;
            for (unsigned x = 0; x < w; x++) {
                uint32_t p = s[x], r = (p >> 11) & 31, g = (p >> 5) & 63, b = p & 31;
                r = (r << 3) | (r >> 2); g = (g << 2) | (g >> 4); b = (b << 3) | (b >> 2);
                dst[x] = 0xFF000000u | (b << 16) | (g << 8) | r;
            }
        } else {
            const uint16_t* s = (const uint16_t*)row;
            for (unsigned x = 0; x < w; x++) {
                uint32_t p = s[x], r = (p >> 10) & 31, g = (p >> 5) & 31, b = p & 31;
                r = (r << 3) | (r >> 2); g = (g << 3) | (g >> 2); b = (b << 3) | (b >> 2);
                dst[x] = 0xFF000000u | (b << 16) | (g << 8) | r;
            }
        }
    }
    g_have = true;
}

static size_t audio_batch(const int16_t* d, size_t frames) {
    std::lock_guard<std::mutex> l(g_amx);
    for (size_t i = 0; i < frames * 2; i++) g_ring[(g_wr++) % RING] = d[i];
    if (g_wr - g_rd > 16384) g_rd = g_wr - 8192;  // limita latencia (~190 ms)
    return frames;
}
static void audio_one(int16_t l, int16_t r) { int16_t t[2] = {l, r}; audio_batch(t, 1); }
static void poll_cb(void) {}
static int16_t input_cb(unsigned port, unsigned dev, unsigned idx, unsigned id) {
    if (port != 0) return 0;
    dev &= 0xFF;
    if (dev == 1) { if (id == 256) return (int16_t)(g_mask & 0xFFFF); return (g_mask >> id) & 1; }
    if (dev == 5) {
        if (idx == 0) return id == 0 ? g_lx : id == 1 ? g_ly : 0;
        if (idx == 1) return id == 0 ? g_rx : id == 1 ? g_ry : 0;
    }
    return 0;
}

// ---------- GL ----------
static GLuint compile(GLenum t, const char* s) {
    GLuint sh = glCreateShader(t);
    glShaderSource(sh, 1, &s, nullptr);
    glCompileShader(sh);
    return sh;
}

static void setupFbo() {
    g_fboW = g_av.geometry.max_width ? g_av.geometry.max_width : 640;
    g_fboH = g_av.geometry.max_height ? g_av.geometry.max_height : 480;
    glGenTextures(1, &g_fbotex);
    glBindTexture(GL_TEXTURE_2D, g_fbotex);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, g_fboW, g_fboH, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glGenFramebuffers(1, &g_fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, g_fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, g_fbotex, 0);
    if (g_hwcb.depth || g_hwcb.stencil) {
        glGenRenderbuffers(1, &g_rbo);
        glBindRenderbuffer(GL_RENDERBUFFER, g_rbo);
        if (g_hwcb.stencil) {
            glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, g_fboW, g_fboH);
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, g_rbo);
        } else {
            glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, g_fboW, g_fboH);
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, g_rbo);
        }
    }
    GLenum st = glCheckFramebufferStatus(GL_FRAMEBUFFER);
    stage("FBO %ux%u status=0x%x (0x8cd5 = ok)", g_fboW, g_fboH, (unsigned)st);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
}

static void draw(int sw, int sh) {
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    if (g_es3) glBindVertexArray(0);
    glDisable(GL_SCISSOR_TEST); glDisable(GL_DEPTH_TEST); glDisable(GL_STENCIL_TEST);
    glDisable(GL_BLEND); glDisable(GL_CULL_FACE);
    glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
    glViewport(0, 0, sw, sh);
    glClearColor(0, 0, 0, 1);
    glClear(GL_COLOR_BUFFER_BIT);
    if (!g_have || !g_w || !g_h || !g_prog) return;

    float ar = g_av.geometry.aspect_ratio;
    if (ar <= 0.f) ar = (float)g_w / (float)g_h;
    float vw = (float)sw, vh = vw / ar;
    if (vh > sh) { vh = (float)sh; vw = vh * ar; }
    float x0 = (sw - vw) / 2.f;
    float y0 = (sh > sw) ? (sh - vh) : (sh - vh) / 2.f;  // retrato: jogo no topo

    float u, v; bool flip;
    glActiveTexture(GL_TEXTURE0);
    if (g_hwframe && g_fbotex) {
        glBindTexture(GL_TEXTURE_2D, g_fbotex);
        u = (float)g_w / g_fboW; v = (float)g_h / g_fboH;
        flip = !g_hwcb.bottom_left_origin;
    } else {
        glBindTexture(GL_TEXTURE_2D, g_tex);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
        if (g_es3) glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, g_w, g_h, 0, GL_RGBA, GL_UNSIGNED_BYTE, g_pix.data());
        u = 1.f; v = 1.f; flip = true;
    }
    float t0 = flip ? v : 0.f, t1 = flip ? 0.f : v;
    float quad[16] = {
        -1.f, -1.f, 0.f, t0,
         1.f, -1.f, u,   t0,
        -1.f,  1.f, 0.f, t1,
         1.f,  1.f, u,   t1 };
    glViewport((GLint)x0, (GLint)y0, (GLsizei)vw, (GLsizei)vh);
    glUseProgram(g_prog);
    for (int i = 0; i < 16; i++) glDisableVertexAttribArray(i);
    glBindBuffer(GL_ARRAY_BUFFER, g_vbo);
    glBufferData(GL_ARRAY_BUFFER, sizeof(quad), quad, GL_STREAM_DRAW);
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 16, (void*)0);
    glEnableVertexAttribArray(1);
    glVertexAttribPointer(1, 2, GL_FLOAT, GL_FALSE, 16, (void*)8);
    glUniform1i(glGetUniformLocation(g_prog, "uTex"), 0);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glBindBuffer(GL_ARRAY_BUFFER, 0);
}

// ---------- SRAM ----------
static std::string baseName(const std::string& p) {
    size_t s = p.find_last_of('/');
    std::string n = (s == std::string::npos) ? p : p.substr(s + 1);
    size_t d = n.find_last_of('.');
    return d == std::string::npos ? n : n.substr(0, d);
}
static void loadSram() {
    if (!r_mem_size || !r_mem_data) return;
    size_t sz = r_mem_size(0); void* mem = r_mem_data(0);
    if (!sz || !mem) return;
    FILE* f = fopen(g_srm.c_str(), "rb");
    if (!f) return;
    size_t n = fread(mem, 1, sz, f); (void)n;
    fclose(f);
}
static void writeSram() {
    if (!g_loaded || !r_mem_size || !r_mem_data) return;
    size_t sz = r_mem_size(0); void* mem = r_mem_data(0);
    if (!sz || !mem) return;
    FILE* f = fopen(g_srm.c_str(), "wb");
    if (!f) return;
    fwrite(mem, 1, sz, f);
    fclose(f);
}

static void unloadCore() {
    if (g_loaded) {
        writeSram();
        if (g_hw && g_hwcb.context_destroy) g_hwcb.context_destroy();
        r_unload();
        r_deinit();
    }
    if (g_lib) { dlclose(g_lib); g_lib = nullptr; }
    g_loaded = false; g_hw = false; g_have = false; g_hwframe = false;
    if (g_fbo) { glDeleteFramebuffers(1, &g_fbo); g_fbo = 0; }
    if (g_fbotex) { glDeleteTextures(1, &g_fbotex); g_fbotex = 0; }
    if (g_rbo) { glDeleteRenderbuffers(1, &g_rbo); g_rbo = 0; }
    std::lock_guard<std::mutex> l(g_amx);
    g_rd = g_wr = 0;
}

static std::string jstr(JNIEnv* env, jstring s) {
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string r = c ? c : "";
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

// ---------- JNI ----------
extern "C" {

JNIEXPORT void JNICALL Java_org_retromax_Native_glInit(JNIEnv*, jclass, jboolean es3) {
    g_es3 = es3;
    g_fbo = g_fbotex = g_rbo = 0;  // contexto novo: ids antigos invalidos
    const char* vs = "attribute vec2 aPos; attribute vec2 aTex; varying vec2 vTex;"
                     "void main(){ gl_Position = vec4(aPos, 0.0, 1.0); vTex = aTex; }";
    const char* fs = "precision mediump float; varying vec2 vTex; uniform sampler2D uTex;"
                     "void main(){ gl_FragColor = texture2D(uTex, vTex); }";
    g_prog = glCreateProgram();
    glAttachShader(g_prog, compile(GL_VERTEX_SHADER, vs));
    glAttachShader(g_prog, compile(GL_FRAGMENT_SHADER, fs));
    glBindAttribLocation(g_prog, 0, "aPos");
    glBindAttribLocation(g_prog, 1, "aTex");
    glLinkProgram(g_prog);
    glGenBuffers(1, &g_vbo);
    glGenTextures(1, &g_tex);
    glBindTexture(GL_TEXTURE_2D, g_tex);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    const char* gr = (const char*)glGetString(GL_RENDERER);
    const char* gv = (const char*)glGetString(GL_VERSION);
    stage("GL: %s | %s | es3=%d", gr ? gr : "?", gv ? gv : "?", (int)es3);
}

JNIEXPORT jboolean JNICALL Java_org_retromax_Native_load(JNIEnv* env, jclass, jstring jcore, jstring jrom, jstring jsys, jstring jsave) {
    unloadCore();
    std::string core = jstr(env, jcore), rom = jstr(env, jrom);
    g_sys = jstr(env, jsys); g_save = jstr(env, jsave);
    g_srm = g_save + "/" + baseName(rom) + ".srm";

    g_lib = dlopen(core.c_str(), RTLD_NOW);
    if (!g_lib) { stage("ERRO dlopen: %s", dlerror()); return JNI_FALSE; }
    stage("dlopen ok: %s", core.c_str());
    bool ok = sym(r_set_env, "retro_set_environment") && sym(r_set_video, "retro_set_video_refresh") &&
              sym(r_set_audio, "retro_set_audio_sample") && sym(r_set_audio_batch, "retro_set_audio_sample_batch") &&
              sym(r_set_poll, "retro_set_input_poll") && sym(r_set_input, "retro_set_input_state") &&
              sym(r_init, "retro_init") && sym(r_deinit, "retro_deinit") &&
              sym(r_get_info, "retro_get_system_info") && sym(r_get_av, "retro_get_system_av_info") &&
              sym(r_load, "retro_load_game") && sym(r_unload, "retro_unload_game") && sym(r_run, "retro_run");
    sym(r_mem_data, "retro_get_memory_data");
    sym(r_mem_size, "retro_get_memory_size");
    if (!ok) { dlclose(g_lib); g_lib = nullptr; return JNI_FALSE; }

    g_hw = false; g_fmt = 0; g_have = false; g_hwframe = false;
    r_set_env(env_cb);
    r_set_video(video_cb);
    r_set_audio(audio_one);
    r_set_audio_batch(audio_batch);
    r_set_poll(poll_cb);
    r_set_input(input_cb);
    r_init();
    stage("retro_init ok");

    retro_system_info info; memset(&info, 0, sizeof(info));
    r_get_info(&info);
    stage("core: %s %s | need_fullpath=%d", info.library_name ? info.library_name : "?", info.library_version ? info.library_version : "?", (int)info.need_fullpath);
    retro_game_info gi; memset(&gi, 0, sizeof(gi));
    gi.path = rom.c_str();
    std::vector<uint8_t> buf;
    if (!info.need_fullpath) {
        FILE* f = fopen(rom.c_str(), "rb");
        if (!f) { stage("ERRO rom nao abriu: %s", rom.c_str()); r_deinit(); dlclose(g_lib); g_lib = nullptr; return JNI_FALSE; }
        fseek(f, 0, SEEK_END); long sz = ftell(f); fseek(f, 0, SEEK_SET);
        buf.resize(sz > 0 ? (size_t)sz : 0);
        size_t n = fread(buf.data(), 1, buf.size(), f); (void)n;
        fclose(f);
        gi.data = buf.data(); gi.size = buf.size();
        stage("rom lida: %lu bytes", (unsigned long)buf.size());
    }
    stage("chamando retro_load_game...");
    if (!r_load(&gi)) {
        stage("ERRO retro_load_game falhou (hw=%d fmt=%d)", (int)g_hw, g_fmt);
        r_deinit(); dlclose(g_lib); g_lib = nullptr; g_hw = false;
        return JNI_FALSE;
    }
    std::vector<uint8_t>().swap(buf);
    r_get_av(&g_av);
    stage("load ok: hw=%d fmt=%d av=%ux%u max=%ux%u fps=%.2f audio=%.0f", (int)g_hw, g_fmt,
          g_av.geometry.base_width, g_av.geometry.base_height, g_av.geometry.max_width, g_av.geometry.max_height,
          g_av.timing.fps, g_av.timing.sample_rate);
    if (g_hw) {
        setupFbo();
        stage("chamando context_reset...");
        if (g_hwcb.context_reset) g_hwcb.context_reset();
        stage("context_reset ok");
    }
    g_loaded = true;
    g_fc = 0;
    loadSram();
    stage("pronto, rodando");
    return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_org_retromax_Native_frame(JNIEnv*, jclass, jint sw, jint sh) {
    if (g_loaded) {
        if (g_hw) glBindFramebuffer(GL_FRAMEBUFFER, g_fbo);
        r_run();
        g_fc++;
        if (g_fc == 1) stage("primeiro frame ok");
        else if (g_fc == 300) stage("300 frames ok");
    }
    draw(sw, sh);
}

JNIEXPORT void JNICALL Java_org_retromax_Native_input(JNIEnv*, jclass, jint mask, jint lx, jint ly, jint rx, jint ry) {
    g_mask = mask; g_lx = lx; g_ly = ly; g_rx = rx; g_ry = ry;
}

JNIEXPORT jint JNICALL Java_org_retromax_Native_readAudio(JNIEnv* env, jclass, jshortArray arr, jint n) {
    std::lock_guard<std::mutex> l(g_amx);
    size_t avail = g_wr - g_rd;
    size_t cnt = avail < (size_t)n ? avail : (size_t)n;
    if (!cnt) return 0;
    jshort* p = env->GetShortArrayElements(arr, nullptr);
    for (size_t i = 0; i < cnt; i++) p[i] = g_ring[(g_rd + i) % RING];
    g_rd += cnt;
    env->ReleaseShortArrayElements(arr, p, 0);
    return (jint)cnt;
}

JNIEXPORT jint JNICALL Java_org_retromax_Native_sampleRate(JNIEnv*, jclass) {
    return g_loaded ? (jint)g_av.timing.sample_rate : 0;
}

JNIEXPORT void JNICALL Java_org_retromax_Native_saveSram(JNIEnv*, jclass) { writeSram(); }

JNIEXPORT void JNICALL Java_org_retromax_Native_setLog(JNIEnv* env, jclass, jstring p) {
    g_logPath = jstr(env, p);
    g_logLines = 0;
    FILE* f = fopen(g_logPath.c_str(), "w");
    if (f) { fputs("INICIO\n", f); fclose(f); }
}

JNIEXPORT void JNICALL Java_org_retromax_Native_stage(JNIEnv* env, jclass, jstring m) {
    std::string s = jstr(env, m);
    stage("%s", s.c_str());
}

}  // extern "C"

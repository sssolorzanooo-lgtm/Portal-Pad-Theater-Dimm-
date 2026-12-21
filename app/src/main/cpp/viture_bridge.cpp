// Copyright (c) PortalPad. Integrates official VITURE Glasses SDK for Android.
#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <chrono>
#include <cstring>
#include <mutex>
#include <thread>

#include "viture_version.h"
#include "viture_glasses_provider.h"
#include "viture_device.h"
#include "viture_device_carina.h"
#include "viture_protocol_public.h"
#include "viture_result.h"

#define LOG_TAG "VitureBridge"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN,  LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::mutex             g_lifecycle_mtx;
XRDeviceProviderHandle g_handle      = nullptr;
int                    g_pid         = -1;
int                    g_device_type = -1;
bool                   g_imu_open    = false;

std::atomic<bool> g_carina_poll_running{false};
std::thread       g_carina_poll_thread;

struct PoseState {
    std::mutex mtx;
    // Gen1/Gen2: [roll, pitch, yaw, qw, qx, qy, qz] (degrees in NWU frame)
    // Carina:    [px, py, pz, qw, qx, qy, qz] (OpenGL Y-up frame)
    float      data[7]     = {};
    uint64_t   sequence    = 0;
    int        pose_status = 0;
    int        device_type = -1;
};
PoseState g_pose;

struct FilmState {
    std::mutex mtx;
    float      voltage       = 0.0f;
    int        raw_level     = -1;
    int        max_level     = 0;
    bool       film_readable = false;
    uint64_t   sequence      = 0;
};
FilmState g_film;

struct WearState {
    std::mutex mtx;
    int        status   = -1;  // -1 = unknown/unsupported, 0 = not worn, 1 = worn
    uint64_t   sequence = 0;
};
WearState g_wear;

void reset_states() {
    {
        std::lock_guard<std::mutex> lk(g_pose.mtx);
        std::memset(g_pose.data, 0, sizeof(g_pose.data));
        g_pose.sequence    = 0;
        g_pose.pose_status = 0;
        g_pose.device_type = -1;
    }
    {
        std::lock_guard<std::mutex> lk(g_film.mtx);
        g_film.voltage       = 0.0f;
        g_film.raw_level     = -1;
        g_film.max_level     = 0;
        g_film.film_readable = false;
        g_film.sequence      = 0;
    }
    {
        std::lock_guard<std::mutex> lk(g_wear.mtx);
        g_wear.status   = -1;
        g_wear.sequence = 0;
    }
}

void state_cb(int glass_state_id, int glass_value) {
    if (glass_state_id == VITURE_CALLBACK_ID_ELECTROCHROMIC_FILM) {
        std::lock_guard<std::mutex> lk(g_film.mtx);
        g_film.raw_level = glass_value;
        if (g_film.max_level > 0) {
            float normalized = static_cast<float>(glass_value) / static_cast<float>(g_film.max_level);
            if (normalized < 0.0f) normalized = 0.0f;
            if (normalized > 1.0f) normalized = 1.0f;
            g_film.voltage = normalized;
            g_film.film_readable = true;
        }
        g_film.sequence++;
        LOGI("state_cb film raw=%d max=%d voltage=%.3f", glass_value, g_film.max_level, g_film.voltage);
    } else if (glass_state_id == VITURE_CALLBACK_ID_WEAR_STATUS) {
        if (glass_value == 0 || glass_value == 1) {
            std::lock_guard<std::mutex> lk(g_wear.mtx);
            g_wear.status = glass_value;
            g_wear.sequence++;
            LOGI("state_cb wear_status=%d", glass_value);
        }
    }
}

void imu_pose_cb(float* data, uint64_t /*timestamp*/) {
    if (!data) return;
    std::lock_guard<std::mutex> lk(g_pose.mtx);
    std::memcpy(g_pose.data, data, 7 * sizeof(float));
    g_pose.sequence++;
}

void carina_poll_loop(XRDeviceProviderHandle handle) {
    float pose[7] = {};
    while (g_carina_poll_running.load(std::memory_order_relaxed)) {
        int status = 1;
        int rc = xr_device_provider_get_gl_pose_carina(handle, pose, 0.0, &status);
        if (rc == VITURE_GLASSES_SUCCESS) {
            std::lock_guard<std::mutex> lk(g_pose.mtx);
            std::memcpy(g_pose.data, pose, 7 * sizeof(float));
            g_pose.pose_status = status;
            g_pose.sequence++;
        }
        // ~33 Hz polling is plenty for human head look-down detection and keeps USB load light.
        std::this_thread::sleep_for(std::chrono::milliseconds(30));
    }
}

void stop_carina_poll_locked() {
    g_carina_poll_running.store(false, std::memory_order_relaxed);
    if (g_carina_poll_thread.joinable()) {
        g_carina_poll_thread.join();
    }
}

void teardown_handle_locked() {
    stop_carina_poll_locked();
    if (g_handle) {
        if (g_imu_open && g_device_type != XR_DEVICE_TYPE_VITURE_CARINA) {
            xr_device_provider_close_imu(g_handle, VITURE_IMU_MODE_POSE);
        }
        g_imu_open = false;
        xr_device_provider_stop(g_handle);
        xr_device_provider_shutdown(g_handle);
        xr_device_provider_destroy(g_handle);
        g_handle = nullptr;
    }
    g_pid = -1;
    g_device_type = -1;
    reset_states();
}

int pick_imu_frequency(int pid) {
    // Prefer 60Hz (lowest bandwidth/CPU) and step up only if a model rejects it.
    const int candidates[] = {
        VITURE_IMU_FREQUENCY_LOW,
        VITURE_IMU_FREQUENCY_MEDIUM_LOW,
        VITURE_IMU_FREQUENCY_MEDIUM,
        VITURE_IMU_FREQUENCY_MEDIUM_HIGH,
        VITURE_IMU_FREQUENCY_HIGH,
    };
    for (int freq : candidates) {
        if (xr_device_provider_is_product_support_imu_frequency(pid, VITURE_IMU_MODE_POSE, freq) == 1) {
            return freq;
        }
    }
    return VITURE_IMU_FREQUENCY_LOW;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeGetVersion(JNIEnv* env, jobject) {
    const char* v = GetVersionString();
    return env->NewStringUTF(v ? v : "");
}

JNIEXPORT jboolean JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeIsProductIdValid(JNIEnv*, jobject, jint pid) {
    return xr_device_provider_is_product_id_valid(pid) == 1 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeIsProductSupportNativeDof(JNIEnv*, jobject, jint pid) {
    return xr_device_provider_is_product_support_native_dof(pid) == 1 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeGetMarketName(JNIEnv* env, jobject, jint pid) {
    char buf[128] = {};
    int len = sizeof(buf) - 1;
    int rc = xr_device_provider_get_market_name(pid, buf, &len);
    if (rc == VITURE_GLASSES_SUCCESS && buf[0] != '\0') {
        return env->NewStringUTF(buf);
    }
    return env->NewStringUTF("");
}

JNIEXPORT jint JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeOpen(JNIEnv*, jobject, jint pid, jint fd) {
    std::lock_guard<std::mutex> lk(g_lifecycle_mtx);
    teardown_handle_locked();

    // Error-only SDK logging to avoid spamming logcat.
    xr_device_provider_set_log_level(1);

    XRDeviceProviderHandle handle = xr_device_provider_create(pid, fd);
    if (!handle) {
        LOGE("xr_device_provider_create failed pid=0x%04x fd=%d", pid, fd);
        return VITURE_GLASSES_ERROR_UNKNOWN;
    }

    int dev_type = xr_device_provider_get_device_type(handle);
    if (dev_type == XR_DEVICE_TYPE_VITURE_CARINA) {
        // 3DOF mode is sufficient for head-pitch look-down detection and avoids camera startup.
        int dof_rc = xr_device_provider_set_dof_type_carina(handle, 0);
        if (dof_rc != VITURE_GLASSES_SUCCESS) {
            LOGW("set_dof_type_carina(0) rc=%d", dof_rc);
        }
    }

    int cb_rc = xr_device_provider_register_state_callback(handle, state_cb);
    if (cb_rc != VITURE_GLASSES_SUCCESS) {
        LOGW("register_state_callback rc=%d", cb_rc);
    }

    int init_rc = xr_device_provider_initialize(handle, nullptr, nullptr);
    if (init_rc != VITURE_GLASSES_SUCCESS) {
        LOGE("xr_device_provider_initialize failed rc=%d", init_rc);
        xr_device_provider_destroy(handle);
        return init_rc;
    }

    int start_rc = xr_device_provider_start(handle);
    if (start_rc != VITURE_GLASSES_SUCCESS) {
        LOGE("xr_device_provider_start failed rc=%d", start_rc);
        xr_device_provider_shutdown(handle);
        xr_device_provider_destroy(handle);
        return start_rc;
    }

    g_handle      = handle;
    g_pid         = pid;
    g_device_type = dev_type;
    g_imu_open    = false;

    {
        std::lock_guard<std::mutex> plk(g_pose.mtx);
        g_pose.device_type = dev_type;
    }

    // Query electrochromic film capability (e.g., 1 on One/Pro/Luma/Luma Pro, 8 on Beast,
    // NOT_SUPPORTED on Pro 2).
    int max_film = 0;
    int max_rc = xr_device_provider_get_value_max(handle, VITURE_VALUE_ID_ELECTROCHROMIC_FILM, &max_film);
    float initial_voltage = 0.0f;
    int film_rc = VITURE_GLASSES_ERROR_NOT_SUPPORTED;
    if (max_rc == VITURE_GLASSES_SUCCESS && max_film > 0) {
        film_rc = xr_device_provider_get_film_mode(handle, &initial_voltage);
    }

    {
        std::lock_guard<std::mutex> flk(g_film.mtx);
        g_film.max_level = (max_rc == VITURE_GLASSES_SUCCESS && max_film > 0) ? max_film : 0;
        if (film_rc == VITURE_GLASSES_SUCCESS) {
            if (initial_voltage < 0.0f) initial_voltage = 0.0f;
            if (initial_voltage > 1.0f) initial_voltage = 1.0f;
            g_film.voltage = initial_voltage;
            g_film.raw_level = static_cast<int>(initial_voltage * g_film.max_level + 0.5f);
            g_film.film_readable = true;
            g_film.sequence++;
        }
    }

    // Query initial wear status (Gen2 devices only; safely ignored on unsupported models).
    uint8_t initial_wear = 0;
    int wear_rc = xr_device_provider_get_wear_status(handle, &initial_wear);
    if (wear_rc == VITURE_GLASSES_SUCCESS && (initial_wear == 0 || initial_wear == 1)) {
        std::lock_guard<std::mutex> wlk(g_wear.mtx);
        g_wear.status = static_cast<int>(initial_wear);
        g_wear.sequence++;
    }

    LOGI("Opened VITURE pid=0x%04x type=%d maxFilm=%d (maxRc=%d) initFilm=%.3f (filmRc=%d) initWear=%u (wearRc=%d)",
         pid, dev_type, max_film, max_rc, initial_voltage, film_rc, initial_wear, wear_rc);
    return VITURE_GLASSES_SUCCESS;
}

JNIEXPORT void JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeClose(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lk(g_lifecycle_mtx);
    teardown_handle_locked();
    LOGI("Closed VITURE session");
}

JNIEXPORT jint JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeGetDeviceType(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lk(g_lifecycle_mtx);
    return g_device_type;
}

JNIEXPORT jint JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeGetMaxFilmLevel(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lk(g_film.mtx);
    return g_film.max_level;
}

JNIEXPORT jfloat JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeReadFilmVoltage(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lk(g_lifecycle_mtx);
    if (!g_handle) return -1.0f;
    float voltage = 0.0f;
    int rc = xr_device_provider_get_film_mode(g_handle, &voltage);
    if (rc != VITURE_GLASSES_SUCCESS) {
        return -1.0f;
    }
    if (voltage < 0.0f) voltage = 0.0f;
    if (voltage > 1.0f) voltage = 1.0f;
    {
        std::lock_guard<std::mutex> flk(g_film.mtx);
        g_film.voltage = voltage;
        if (g_film.max_level > 0) {
            g_film.raw_level = static_cast<int>(voltage * g_film.max_level + 0.5f);
        }
        g_film.film_readable = true;
        g_film.sequence++;
    }
    return voltage;
}

JNIEXPORT jint JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeSetFilmVoltage(JNIEnv*, jobject, jfloat voltage) {
    std::lock_guard<std::mutex> lk(g_lifecycle_mtx);
    if (!g_handle) return VITURE_GLASSES_ERROR_USB_UNAVAILABLE;
    float clamped = voltage;
    if (clamped < 0.0f) clamped = 0.0f;
    if (clamped > 1.0f) clamped = 1.0f;
    int rc = xr_device_provider_set_film_mode(g_handle, clamped);
    if (rc == VITURE_GLASSES_SUCCESS) {
        std::lock_guard<std::mutex> flk(g_film.mtx);
        g_film.voltage = clamped;
        if (g_film.max_level > 0) {
            g_film.raw_level = static_cast<int>(clamped * g_film.max_level + 0.5f);
        }
        g_film.film_readable = true;
        g_film.sequence++;
    } else {
        LOGW("set_film_mode(%.3f) failed rc=%d", clamped, rc);
    }
    return rc;
}

JNIEXPORT jfloat JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeGetCachedFilmVoltage(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> flk(g_film.mtx);
    return g_film.film_readable ? g_film.voltage : -1.0f;
}

JNIEXPORT jlong JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeGetFilmSequence(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> flk(g_film.mtx);
    return static_cast<jlong>(g_film.sequence);
}

JNIEXPORT jint JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeGetWearStatus(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> wlk(g_wear.mtx);
    return g_wear.status;
}

JNIEXPORT jlong JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeGetWearSequence(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> wlk(g_wear.mtx);
    return static_cast<jlong>(g_wear.sequence);
}

JNIEXPORT jint JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeOpenImu(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lk(g_lifecycle_mtx);
    if (!g_handle) return VITURE_GLASSES_ERROR_USB_UNAVAILABLE;
    if (g_imu_open) return VITURE_GLASSES_SUCCESS;

    if (g_device_type == XR_DEVICE_TYPE_VITURE_CARINA) {
        stop_carina_poll_locked();
        g_carina_poll_running.store(true, std::memory_order_relaxed);
        XRDeviceProviderHandle handle = g_handle;
        g_carina_poll_thread = std::thread([handle]() { carina_poll_loop(handle); });
        g_imu_open = true;
        LOGI("Started Carina pose poll loop");
        return VITURE_GLASSES_SUCCESS;
    }

    int cb_rc = xr_device_provider_register_imu_pose_callback(g_handle, imu_pose_cb);
    if (cb_rc != VITURE_GLASSES_SUCCESS) {
        LOGE("register_imu_pose_callback failed rc=%d", cb_rc);
        return cb_rc;
    }
    int freq = pick_imu_frequency(g_pid);
    int open_rc = xr_device_provider_open_imu(g_handle, VITURE_IMU_MODE_POSE, static_cast<uint8_t>(freq));
    if (open_rc != VITURE_GLASSES_SUCCESS) {
        LOGE("open_imu(freq=%d) failed rc=%d", freq, open_rc);
        return open_rc;
    }
    g_imu_open = true;
    LOGI("Opened IMU pose stream at freq=%d", freq);
    return VITURE_GLASSES_SUCCESS;
}

JNIEXPORT jint JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeCloseImu(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lk(g_lifecycle_mtx);
    if (!g_handle) return VITURE_GLASSES_SUCCESS;
    if (!g_imu_open) return VITURE_GLASSES_SUCCESS;

    if (g_device_type == XR_DEVICE_TYPE_VITURE_CARINA) {
        stop_carina_poll_locked();
        g_imu_open = false;
        return VITURE_GLASSES_SUCCESS;
    }

    int rc = xr_device_provider_close_imu(g_handle, VITURE_IMU_MODE_POSE);
    g_imu_open = false;
    return rc;
}

JNIEXPORT jfloatArray JNICALL
Java_com_portalpad_app_viture_VitureSdkBridge_nativeGetPoseSnapshot(JNIEnv* env, jobject) {
    float snap[9] = {};
    uint64_t seq = 0;
    int dev_type = -1;
    {
        std::lock_guard<std::mutex> lk(g_pose.mtx);
        std::memcpy(snap, g_pose.data, 7 * sizeof(float));
        seq = g_pose.sequence;
        dev_type = g_pose.device_type;
    }
    if (seq == 0) return nullptr;
    snap[7] = static_cast<float>(dev_type);
    snap[8] = static_cast<float>(seq & 0xFFFFFFu);
    jfloatArray out = env->NewFloatArray(9);
    if (!out) return nullptr;
    env->SetFloatArrayRegion(out, 0, 9, snap);
    return out;
}

}  // extern "C"

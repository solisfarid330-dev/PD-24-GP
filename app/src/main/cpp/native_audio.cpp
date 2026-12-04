#include <jni.h>
#include <android/log.h>
#include <oboe/Oboe.h>

#include <memory>
#include <mutex>

namespace {
constexpr const char* kTag = "PD24Audio";

class SilentAudioCallback final : public oboe::AudioStreamDataCallback {
public:
    oboe::DataCallbackResult onAudioReady(
            oboe::AudioStream*,
            void* audioData,
            int32_t numFrames) override {
        auto* output = static_cast<float*>(audioData);
        const int32_t sampleCount = numFrames * 2;
        for (int32_t i = 0; i < sampleCount; ++i) {
            output[i] = 0.0f;
        }
        return oboe::DataCallbackResult::Continue;
    }
};

std::shared_ptr<oboe::AudioStream> gStream;
std::shared_ptr<SilentAudioCallback> gCallback;
std::mutex gStreamMutex;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativeStart(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (gStream && gStream->getState() == oboe::StreamState::Started) {
        return JNI_TRUE;
    }

    gCallback = std::make_shared<SilentAudioCallback>();
    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(oboe::SharingMode::Shared)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(oboe::ChannelCount::Stereo)
            ->setDataCallback(gCallback.get());

    const oboe::Result openResult = builder.openStream(gStream);
    if (openResult != oboe::Result::OK || !gStream) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "openStream failed: %s",
                            oboe::convertToText(openResult));
        gStream.reset();
        gCallback.reset();
        return JNI_FALSE;
    }

    const oboe::Result startResult = gStream->requestStart();
    if (startResult != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "requestStart failed: %s",
                            oboe::convertToText(startResult));
        gStream->close();
        gStream.reset();
        gCallback.reset();
        return JNI_FALSE;
    }

    __android_log_print(ANDROID_LOG_INFO, kTag, "Audio stream started");
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeStop(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (gStream) {
        gStream->requestStop();
        gStream->close();
        gStream.reset();
    }
    gCallback.reset();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pd24gp_MainActivity_nativeSampleRate(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    return gStream ? gStream->getSampleRate() : 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pd24gp_MainActivity_nativeFramesPerBurst(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    return gStream ? gStream->getFramesPerBurst() : 0;
}

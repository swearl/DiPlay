LOCAL_PATH := $(call my-dir)

# 精简移植：仅保留 speex 回声消除模块
# （xcertplay_i2c 属于已删除的 I2C MFI 通道；local_hotspot_radio 属于已删除的 LocalOnlyHotspot 功能）
include $(CLEAR_VARS)
LOCAL_MODULE := speex_echo
LOCAL_SRC_FILES := speex_echo_jni.c \
    speexdsp/mdf.c speexdsp/preprocess.c speexdsp/fftwrap.c \
    speexdsp/kiss_fft.c speexdsp/kiss_fftr.c speexdsp/filterbank.c
LOCAL_C_INCLUDES := $(LOCAL_PATH)/speexdsp $(LOCAL_PATH)/speexdsp/include
LOCAL_CFLAGS := -O2 -DFLOATING_POINT -DUSE_KISS_FFT -DEXPORT= -Wno-unused-parameter
LOCAL_LDLIBS := -lm
include $(BUILD_SHARED_LIBRARY)

# ============================================================================
# libopus：API 19 无平台 audio/opus 编解码组件，CarPlay 语音/电话流的 opus
# 软编软解统一走 native libopus（opus-1.3.1 定点编译）。
# 源码由 scripts/fetch_libopus.py 拉取到 libopus/（不入库，见 shared/.gitignore）；
# 未拉取时跳过本段，clean checkout 也能编译，运行时协商按 PCM-only 降级。
# ============================================================================
ifneq ($(wildcard $(LOCAL_PATH)/libopus/include/opus.h),)

include $(CLEAR_VARS)
LOCAL_MODULE := opus
LOCAL_C_INCLUDES := $(LOCAL_PATH)/libopus/include \
    $(LOCAL_PATH)/libopus/celt \
    $(LOCAL_PATH)/libopus/silk \
    $(LOCAL_PATH)/libopus/silk/fixed \
    $(LOCAL_PATH)/libopus/src
# 定点编译：VAR_ARRAYS 用 C99 变长数组，PACKAGE_VERSION 供 opus_get_version_string 使用
LOCAL_CFLAGS := -DOPUS_BUILD -DFIXED_POINT -DUSE_ALLOCA \
    -DPACKAGE_VERSION=\"1.3.1\" -DEXPORT= \
    -O3 -Wno-unused-parameter -Wno-sign-compare -Wno-implicit-fallthrough
OPUS_SRC := $(wildcard $(LOCAL_PATH)/libopus/celt/*.c) \
    $(wildcard $(LOCAL_PATH)/libopus/silk/*.c) \
    $(wildcard $(LOCAL_PATH)/libopus/silk/fixed/*.c) \
    $(wildcard $(LOCAL_PATH)/libopus/src/*.c)
# 排除演示/比对工具（含 main）
OPUS_SRC := $(filter-out %opus_demo.c %repacketizer_demo.c %opus_compare.c,$(OPUS_SRC))
LOCAL_SRC_FILES := $(OPUS_SRC:$(LOCAL_PATH)/%=%)
include $(BUILD_STATIC_LIBRARY)

include $(CLEAR_VARS)
LOCAL_MODULE := diplay_opus
LOCAL_SRC_FILES := opus_jni.c
LOCAL_C_INCLUDES := $(LOCAL_PATH)/libopus/include
LOCAL_STATIC_LIBRARIES := opus
LOCAL_LDLIBS := -llog
include $(BUILD_SHARED_LIBRARY)

endif

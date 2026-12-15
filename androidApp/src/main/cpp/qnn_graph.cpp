// One QNN context binary with one graph, run with float arrays in and out (2026-12-14: the face portrait's models on
// the Snapdragon 8 Elite's NPU, QnnPortrait.kt; hen: "compile the models with qairt"). The binaries are
// hencohen83/talk-face-sd15-qnn-sm8750 (QAIRT 2.40, tools/face/sd). Loading, the tensors and the burst vote are the
// speech bridge's (qnn_transducer.cpp, qnn_common.h); a graph's inputs and outputs are named by the caller, so their
// order in the binary doesn't matter. The context binary is mapped, not read: the UNet's is 0.9 GB.

#include <android/log.h>
#include <fcntl.h>
#include <jni.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include <cstdarg>
#include <functional>

#include "HTP/QnnHtpDevice.h"
#include "HTP/QnnHtpPerfInfrastructure.h"
#include "qnn_common.h"

#define TAG "QnnGraph"
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

namespace {

class OneGraph {
 public:
  OneGraph(const std::string &libDir, const std::string &path) {
    backendLib_ = dlopen((libDir + "/libQnnHtp.so").c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!backendLib_) Fail(std::string("libQnnHtp.so: ") + dlerror());
    systemLib_ = dlopen((libDir + "/libQnnSystem.so").c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!systemLib_) Fail(std::string("libQnnSystem.so: ") + dlerror());

    auto providers = reinterpret_cast<QnnInterfaceGetProvidersFnType>(dlsym(backendLib_, "QnnInterface_getProviders"));
    if (!providers) Fail("no QnnInterface_getProviders");
    const QnnInterface_t **list = nullptr;
    uint32_t n = 0;
    Check(providers(&list, &n), "QnnInterface_getProviders");
    if (!list || n == 0) Fail("no QNN interface");
    qnn_ = list[0]->QNN_INTERFACE_VER_NAME;

    auto sysProviders =
        reinterpret_cast<QnnSystemInterfaceGetProvidersFnType>(dlsym(systemLib_, "QnnSystemInterface_getProviders"));
    if (!sysProviders) Fail("no QnnSystemInterface_getProviders");
    const QnnSystemInterface_t **sysList = nullptr;
    n = 0;
    Check(sysProviders(&sysList, &n), "QnnSystemInterface_getProviders");
    if (!sysList || n == 0) Fail("no QNN system interface");
    system_ = sysList[0]->QNN_SYSTEM_INTERFACE_VER_NAME;

    Check(qnn_.logCreate(Log, QNN_LOG_LEVEL_WARN, &log_), "logCreate");
    Check(qnn_.backendCreate(log_, nullptr, &backend_), "backendCreate");
    Check(qnn_.deviceCreate(log_, nullptr, &device_), "deviceCreate");
    Load(path);
  }

  ~OneGraph() {
    Burst(false);
    if (graph_.context) qnn_.contextFree(graph_.context, nullptr);
    if (device_) qnn_.deviceFree(device_);
    if (backend_) qnn_.backendFree(backend_);
    if (log_) qnn_.logFree(log_);
    if (systemLib_) dlclose(systemLib_);
    if (backendLib_) dlclose(backendLib_);
  }

  Tensor &At(const std::string &name) { return graph_.At(name); }

  void Run() {
    std::vector<Qnn_Tensor_t> in, out;
    for (auto &t : graph_.inputs) in.push_back(t->t);
    for (auto &t : graph_.outputs) out.push_back(t->t);
    Check(qnn_.graphExecute(graph_.handle, in.data(), static_cast<uint32_t>(in.size()), out.data(),
                            static_cast<uint32_t>(out.size()), nullptr, nullptr),
          "graphExecute");
  }

  /** The HTP at full clock while a portrait is drawn, as the speech bridge does for a push. */
  void Burst(bool on) {
    if (!on) {
      if (powerId_ && perf_) perf_->destroyPowerConfigId(powerId_);
      powerId_ = 0;
      return;
    }
    if (powerId_) return;
    QnnDevice_Infrastructure_t infra = nullptr;
    Check(qnn_.deviceGetInfrastructure(&infra), "deviceGetInfrastructure");
    auto *htp = reinterpret_cast<QnnHtpDevice_Infrastructure_t *>(infra);
    if (!htp || htp->infraType != QNN_HTP_DEVICE_INFRASTRUCTURE_TYPE_PERF) Fail("no HTP perf infrastructure");
    perf_ = &htp->perfInfra;
    Check(perf_->createPowerConfigId(0, 0, &powerId_), "createPowerConfigId");

    QnnHtpPerfInfrastructure_PowerConfig_t dcvs;
    std::memset(&dcvs, 0, sizeof(dcvs));
    dcvs.option = QNN_HTP_PERF_INFRASTRUCTURE_POWER_CONFIGOPTION_DCVS_V3;
    auto &v = dcvs.dcvsV3Config;
    v.contextId = powerId_;
    v.setDcvsEnable = 1;
    v.dcvsEnable = 0;
    v.powerMode = QNN_HTP_PERF_INFRASTRUCTURE_POWERMODE_PERFORMANCE_MODE;
    v.setSleepLatency = 1;
    v.sleepLatency = 40;
    v.setSleepDisable = 1;
    v.sleepDisable = 1;
    v.setBusParams = 1;
    v.busVoltageCornerMin = v.busVoltageCornerTarget = v.busVoltageCornerMax = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
    v.setCoreParams = 1;
    v.coreVoltageCornerMin = v.coreVoltageCornerTarget = v.coreVoltageCornerMax = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
    const QnnHtpPerfInfrastructure_PowerConfig_t *configs[] = {&dcvs, nullptr};
    Check(perf_->setPowerConfig(powerId_, configs), "setPowerConfig");
  }

 private:
  static void Log(const char *fmt, QnnLog_Level_t level, uint64_t, va_list args) {
    if (level <= QNN_LOG_LEVEL_WARN) __android_log_vprint(ANDROID_LOG_WARN, TAG, fmt, args);
  }

  void Load(const std::string &path) {
    int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) Fail(path + ": not opened");
    struct stat st {};
    fstat(fd, &st);
    size_t size = static_cast<size_t>(st.st_size);
    void *bytes = mmap(nullptr, size, PROT_READ, MAP_PRIVATE, fd, 0);
    close(fd);
    if (bytes == MAP_FAILED) Fail(path + ": not mapped");
    std::unique_ptr<void, std::function<void(void *)>> mapped(bytes, [size](void *p) { munmap(p, size); });

    QnnSystemContext_Handle_t sys = nullptr;
    Check(system_.systemContextCreate(&sys), "systemContextCreate");
    std::unique_ptr<void, std::function<void(void *)>> sysFree(sys, [this](void *p) {
      system_.systemContextFree(static_cast<QnnSystemContext_Handle_t>(p));
    });
    const QnnSystemContext_BinaryInfo_t *info = nullptr;
    Qnn_ContextBinarySize_t infoSize = 0;
    Check(system_.systemContextGetBinaryInfo(sys, bytes, size, &info, &infoSize), "systemContextGetBinaryInfo");

    uint32_t graphs = 0;
    const QnnSystemContext_GraphInfo_t *list = nullptr;
    switch (info->version) {
      case QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_1:
        graphs = info->contextBinaryInfoV1.numGraphs, list = info->contextBinaryInfoV1.graphs;
        break;
      case QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_2:
        graphs = info->contextBinaryInfoV2.numGraphs, list = info->contextBinaryInfoV2.graphs;
        break;
      case QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_3:
        graphs = info->contextBinaryInfoV3.numGraphs, list = info->contextBinaryInfoV3.graphs;
        break;
      default:
        Fail(path + ": binary info version " + std::to_string(info->version));
    }
    if (graphs < 1 || !list) Fail(path + ": no graph");

    const char *name = nullptr;
    uint32_t nIn = 0, nOut = 0;
    const Qnn_Tensor_t *ins = nullptr, *outs = nullptr;
    const auto &g = list[0];
    switch (g.version) {
      case QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_1:
        name = g.graphInfoV1.graphName, nIn = g.graphInfoV1.numGraphInputs, ins = g.graphInfoV1.graphInputs,
        nOut = g.graphInfoV1.numGraphOutputs, outs = g.graphInfoV1.graphOutputs;
        break;
      case QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_2:
        name = g.graphInfoV2.graphName, nIn = g.graphInfoV2.numGraphInputs, ins = g.graphInfoV2.graphInputs,
        nOut = g.graphInfoV2.numGraphOutputs, outs = g.graphInfoV2.graphOutputs;
        break;
      case QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_3:
        name = g.graphInfoV3.graphName, nIn = g.graphInfoV3.numGraphInputs, ins = g.graphInfoV3.graphInputs,
        nOut = g.graphInfoV3.numGraphOutputs, outs = g.graphInfoV3.graphOutputs;
        break;
      default:
        Fail(path + ": graph info version " + std::to_string(g.version));
    }
    for (uint32_t i = 0; i < nIn; i++) graph_.inputs.push_back(Tensor::Of(ins[i]));
    for (uint32_t i = 0; i < nOut; i++) graph_.outputs.push_back(Tensor::Of(outs[i]));
    for (auto &t : graph_.inputs) graph_.byName[t->name] = t.get();
    for (auto &t : graph_.outputs) graph_.byName[t->name] = t.get();
    std::string graphName = name;

    Check(qnn_.contextCreateFromBinary(backend_, device_, nullptr, bytes, size, &graph_.context, nullptr),
          "contextCreateFromBinary");
    Check(qnn_.graphRetrieve(graph_.context, graphName.c_str(), &graph_.handle), "graphRetrieve");
  }

  void *backendLib_ = nullptr;
  void *systemLib_ = nullptr;
  QNN_INTERFACE_VER_TYPE qnn_{};
  QNN_SYSTEM_INTERFACE_VER_TYPE system_{};
  Qnn_LogHandle_t log_ = nullptr;
  Qnn_BackendHandle_t backend_ = nullptr;
  Qnn_DeviceHandle_t device_ = nullptr;
  Graph graph_;
  QnnHtpDevice_PerfInfrastructure_t *perf_ = nullptr;
  uint32_t powerId_ = 0;
};

void Throw(JNIEnv *env, const std::string &message) {
  LOGW("%s", message.c_str());
  env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message.c_str());
}

std::string Str(JNIEnv *env, jstring s) {
  const char *c = env->GetStringUTFChars(s, nullptr);
  std::string out(c);
  env->ReleaseStringUTFChars(s, c);
  return out;
}

OneGraph *Of(jlong h) { return reinterpret_cast<OneGraph *>(h); }

}  // namespace

#define JNI(name) Java_com_chencohen_ptt_face_QnnPortrait_##name

extern "C" {

JNIEXPORT jlong JNICALL JNI(nativeOpen)(JNIEnv *env, jclass, jstring libDir, jstring path) {
  try {
    return reinterpret_cast<jlong>(new OneGraph(Str(env, libDir), Str(env, path)));
  } catch (const Failure &f) {
    Throw(env, f.message);
  } catch (const std::exception &e) {
    Throw(env, e.what());
  }
  return 0;
}

JNIEXPORT void JNICALL JNI(nativeBurst)(JNIEnv *, jclass, jlong h, jboolean on) {
  try {
    Of(h)->Burst(on);
  } catch (const Failure &f) {
    // Slower, not broken.
    LOGW("burst: %s", f.message.c_str());
  }
}

/** Puts [inputs] (by [inNames]) in, runs, and fills [outputs] (by [outNames]). */
JNIEXPORT void JNICALL JNI(nativeRun)(JNIEnv *env, jclass, jlong h, jobjectArray inNames, jobjectArray inputs,
                                      jobjectArray outNames, jobjectArray outputs) {
  try {
    OneGraph *g = Of(h);
    jsize nIn = env->GetArrayLength(inputs);
    for (jsize i = 0; i < nIn; i++) {
      auto name = Str(env, static_cast<jstring>(env->GetObjectArrayElement(inNames, i)));
      auto array = static_cast<jfloatArray>(env->GetObjectArrayElement(inputs, i));
      jsize n = env->GetArrayLength(array);
      float *p = env->GetFloatArrayElements(array, nullptr);
      try {
        g->At(name).Put(p, static_cast<size_t>(n));
      } catch (...) {
        env->ReleaseFloatArrayElements(array, p, JNI_ABORT);
        throw;
      }
      env->ReleaseFloatArrayElements(array, p, JNI_ABORT);
      env->DeleteLocalRef(array);
    }
    g->Run();
    jsize nOut = env->GetArrayLength(outputs);
    for (jsize i = 0; i < nOut; i++) {
      auto name = Str(env, static_cast<jstring>(env->GetObjectArrayElement(outNames, i)));
      auto array = static_cast<jfloatArray>(env->GetObjectArrayElement(outputs, i));
      jsize n = env->GetArrayLength(array);
      float *p = env->GetFloatArrayElements(array, nullptr);
      try {
        g->At(name).Get(p, static_cast<size_t>(n));
      } catch (...) {
        env->ReleaseFloatArrayElements(array, p, JNI_ABORT);
        throw;
      }
      env->ReleaseFloatArrayElements(array, p, 0);
      env->DeleteLocalRef(array);
    }
  } catch (const Failure &f) {
    Throw(env, f.message);
  }
}

JNIEXPORT void JNICALL JNI(nativeClose)(JNIEnv *, jclass, jlong h) { delete Of(h); }

}  // extern "C"

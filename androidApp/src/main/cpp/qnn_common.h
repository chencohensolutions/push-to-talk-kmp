// What the QNN bridges share (qnn_transducer.cpp for speech, qnn_graph.cpp for the face portrait): failures, half
// floats, a graph's tensors with their own buffers (FLOAT_32, FLOAT_16, UFIXED_POINT_16, INT_32), and a loaded graph.
// In an unnamed namespace: each bridge gets its own copy.
#pragma once

#include <dlfcn.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <memory>
#include <string>
#include <unordered_map>
#include <vector>

#include "QnnInterface.h"
#include "System/QnnSystemInterface.h"

namespace {

using QnnInterfaceGetProvidersFnType = Qnn_ErrorHandle_t (*)(const QnnInterface_t ***, uint32_t *);
using QnnSystemInterfaceGetProvidersFnType = Qnn_ErrorHandle_t (*)(const QnnSystemInterface_t ***, uint32_t *);

struct Failure {
  std::string message;
};

[[noreturn]] void Fail(const std::string &m) { throw Failure{m}; }

void Check(Qnn_ErrorHandle_t e, const char *what) {
  if (e != QNN_SUCCESS) Fail(std::string(what) + " failed: " + std::to_string(static_cast<uint64_t>(e)));
}

uint16_t ToHalf(float f) {
  uint32_t x;
  std::memcpy(&x, &f, 4);
  uint32_t sign = (x >> 16) & 0x8000;
  int32_t exp = static_cast<int32_t>((x >> 23) & 0xff) - 127 + 15;
  uint32_t mant = x & 0x7fffff;
  if (((x >> 23) & 0xff) == 0xff) return static_cast<uint16_t>(sign | 0x7c00 | (mant ? 0x200 : 0));
  if (exp >= 31) return static_cast<uint16_t>(sign | 0x7c00);
  if (exp <= 0) {
    if (exp < -10) return static_cast<uint16_t>(sign);
    mant |= 0x800000;
    uint32_t shift = static_cast<uint32_t>(14 - exp);
    uint32_t half = mant >> shift;
    uint32_t rest = mant & ((1u << shift) - 1);
    uint32_t mid = 1u << (shift - 1);
    if (rest > mid || (rest == mid && (half & 1))) half++;
    return static_cast<uint16_t>(sign | half);
  }
  uint32_t half = sign | (static_cast<uint32_t>(exp) << 10) | (mant >> 13);
  uint32_t rest = mant & 0x1fff;
  if (rest > 0x1000 || (rest == 0x1000 && (half & 1))) half++;
  return static_cast<uint16_t>(half);
}

float FromHalf(uint16_t h) {
  uint32_t sign = static_cast<uint32_t>(h & 0x8000) << 16;
  uint32_t exp = (h >> 10) & 0x1f;
  uint32_t mant = h & 0x3ff;
  uint32_t x;
  if (exp == 0) {
    if (mant == 0) {
      x = sign;
    } else {
      exp = 127 - 15 + 1;
      while (!(mant & 0x400)) {
        mant <<= 1;
        exp--;
      }
      x = sign | (exp << 23) | ((mant & 0x3ff) << 13);
    }
  } else if (exp == 31) {
    x = sign | 0x7f800000 | (mant << 13);
  } else {
    x = sign | ((exp - 15 + 127) << 23) | (mant << 13);
  }
  float f;
  std::memcpy(&f, &x, 4);
  return f;
}

/** A graph's tensor, its own copy of what the binary describes, and its buffer. */
struct Tensor {
  Qnn_Tensor_t t = QNN_TENSOR_INIT;
  std::string name;
  std::vector<uint32_t> dims;
  std::vector<uint8_t> data;

  Qnn_DataType_t type() const { return t.v1.dataType; }
  size_t count() const {
    size_t n = 1;
    for (auto d : dims) n *= d;
    return n;
  }

  void Put(const float *p, size_t n) {
    if (n != count()) Fail(name + ": " + std::to_string(n) + " values for " + std::to_string(count()));
    switch (type()) {
      case QNN_DATATYPE_FLOAT_32:
        std::memcpy(data.data(), p, n * 4);
        break;
      case QNN_DATATYPE_FLOAT_16: {
        auto *q = reinterpret_cast<uint16_t *>(data.data());
        for (size_t i = 0; i < n; i++) q[i] = ToHalf(p[i]);
        break;
      }
      case QNN_DATATYPE_UFIXED_POINT_16: {
        float scale = t.v1.quantizeParams.scaleOffsetEncoding.scale;
        int32_t offset = t.v1.quantizeParams.scaleOffsetEncoding.offset;
        auto *q = reinterpret_cast<uint16_t *>(data.data());
        for (size_t i = 0; i < n; i++) {
          long v = std::lround(p[i] / scale) - offset;
          q[i] = static_cast<uint16_t>(v < 0 ? 0 : v > 65535 ? 65535 : v);
        }
        break;
      }
      default:
        Fail(name + ": float values for type " + std::to_string(type()));
    }
  }

  void Put(const int32_t *p, size_t n) {
    if (type() != QNN_DATATYPE_INT_32 || n != count()) Fail(name + ": not " + std::to_string(n) + " int32 values");
    std::memcpy(data.data(), p, n * 4);
  }

  void Get(float *p, size_t n) const {
    if (n != count()) Fail(name + ": room for " + std::to_string(n) + " of " + std::to_string(count()));
    switch (type()) {
      case QNN_DATATYPE_FLOAT_32:
        std::memcpy(p, data.data(), n * 4);
        break;
      case QNN_DATATYPE_FLOAT_16: {
        auto *q = reinterpret_cast<const uint16_t *>(data.data());
        for (size_t i = 0; i < n; i++) p[i] = FromHalf(q[i]);
        break;
      }
      case QNN_DATATYPE_UFIXED_POINT_16: {
        float scale = t.v1.quantizeParams.scaleOffsetEncoding.scale;
        int32_t offset = t.v1.quantizeParams.scaleOffsetEncoding.offset;
        auto *q = reinterpret_cast<const uint16_t *>(data.data());
        for (size_t i = 0; i < n; i++) p[i] = (static_cast<int32_t>(q[i]) + offset) * scale;
        break;
      }
      default:
        Fail(name + ": float values of type " + std::to_string(type()));
    }
  }

  /** Zero, whatever the type stores it as. */
  void Zero() {
    if (type() == QNN_DATATYPE_UFIXED_POINT_16) {
      std::vector<float> zeros(count(), 0.f);
      Put(zeros.data(), zeros.size());
    } else {
      std::fill(data.begin(), data.end(), 0);
    }
  }

  static size_t Bytes(Qnn_DataType_t type) {
    switch (type) {
      case QNN_DATATYPE_FLOAT_32:
      case QNN_DATATYPE_INT_32:
      case QNN_DATATYPE_UINT_32:
        return 4;
      case QNN_DATATYPE_FLOAT_16:
      case QNN_DATATYPE_UFIXED_POINT_16:
      case QNN_DATATYPE_INT_16:
      case QNN_DATATYPE_UINT_16:
        return 2;
      case QNN_DATATYPE_INT_64:
      case QNN_DATATYPE_UINT_64:
        return 8;
      default:
        return 1;
    }
  }

  /** From the binary's description (its memory goes away after loading: everything is copied). */
  static std::unique_ptr<Tensor> Of(const Qnn_Tensor_t &src) {
    auto out = std::make_unique<Tensor>();
    out->t = src;
    out->name = src.v1.name;
    out->dims.assign(src.v1.dimensions, src.v1.dimensions + src.v1.rank);
    out->t.v1.name = out->name.c_str();
    out->t.v1.dimensions = out->dims.data();
    if (src.version == QNN_TENSOR_VERSION_2) out->t.v2.isDynamicDimensions = nullptr;
    if (out->t.v1.quantizeParams.quantizationEncoding != QNN_QUANTIZATION_ENCODING_SCALE_OFFSET &&
        out->t.v1.quantizeParams.quantizationEncoding != QNN_QUANTIZATION_ENCODING_UNDEFINED) {
      Fail(out->name + ": a quantization this bridge doesn't read");
    }
    out->data.resize(out->count() * Bytes(out->t.v1.dataType));
    out->t.v1.memType = QNN_TENSORMEMTYPE_RAW;
    out->t.v1.clientBuf.data = out->data.data();
    out->t.v1.clientBuf.dataSize = static_cast<uint32_t>(out->data.size());
    return out;
  }
};

struct Graph {
  Qnn_ContextHandle_t context = nullptr;
  Qnn_GraphHandle_t handle = nullptr;
  std::vector<std::unique_ptr<Tensor>> inputs, outputs;
  std::unordered_map<std::string, Tensor *> byName;

  Tensor &At(const std::string &name) {
    auto it = byName.find(name);
    if (it == byName.end()) Fail("no tensor '" + name + "'");
    return *it->second;
  }
};

}  // namespace

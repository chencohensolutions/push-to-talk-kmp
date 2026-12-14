#!/bin/bash
# Face pipeline ONNX graphs -> QNN HTP context binaries (QAIRT 2.40, same recipe as transcriptor-kmp scripts/npu/compile.sh).
# Runs inside qairt-build:2.40 with transcriptor-kmp/build/qnn at /workspace (SDK, nopi.so, generate_config.py) and
# ~/Developer/face-sd-test at /face:
#   compile_face.sh <soc> <graph.onnx>...      graph named after its file; output /face/qnn/out-<soc>/
# CALIB=1: w8a16 (8-bit per-channel weights, 16-bit activations), calibrated on /face/qnn/calib/<graph>.txt.
# Otherwise float, 16-bit (--float_bitwidth 16). IO layout kept as in ONNX (NCHW); float IO stays float32.
set -e
soc=$1; shift
out=/face/qnn/out-$soc
export QNN_SDK_ROOT=/workspace/sdk/qairt/2.40.0.251030
export LD_PRELOAD=/workspace/nopi.so
source $QNN_SDK_ROOT/bin/envsetup.sh > /dev/null
export PYTHONPATH=$QNN_SDK_ROOT/lib/python:$PYTHONPATH
mkdir -p $out/logs
step() { local log=$out/logs/$1; shift; "$@" > $log 2>&1 || { tail -30 $log; exit 1; }; }
for in in "$@"; do
  m=$(basename $in .onnx)
  if [ -n "$CALIB" ]; then
    awk -v d=/face/qnn/calib '{for (i = 1; i <= NF; i++) $i = d "/" $i; print}' /face/qnn/calib/$m.txt > $out/calib-$m.txt
    quant=(--input_list $out/calib-$m.txt --use_native_input_files --weights_bitwidth 8 --use_per_channel_quantization
      --use_dynamic_16_bit_weights)
    echo "== $m: w8a16, calibrated on $(wc -l < $out/calib-$m.txt) samples"
  else
    quant=(--float_bitwidth 16)
    echo "== $m: float16"
  fi
  echo "== $m: convert $(date +%T)"
  step $m-converter.txt qnn-onnx-converter --input_network $in --output_path $out/$m.cpp \
    --act_bitwidth 16 --bias_bitwidth 32 "${quant[@]}" --preserve_io --no_simplification $CONV_ARGS
  echo "== $m: config"
  step $m-config.txt python3 /workspace/sherpa-onnx/scripts/qnn/generate_config.py --soc $soc --graph-name $m \
    --output-dir $out/config-$m --qnn-sdk-root $QNN_SDK_ROOT
  echo "== $m: model lib $(date +%T)"
  step $m-libgen.txt python3 $QNN_SDK_ROOT/bin/x86_64-linux-clang/qnn-model-lib-generator -c $out/$m.cpp \
    -b $out/$m.bin -o $out/model_libs -t x86_64-linux-clang
  echo "== $m: context binary $(date +%T)"
  step $m-generator.txt $QNN_SDK_ROOT/bin/x86_64-linux-clang/qnn-context-binary-generator \
    --backend $QNN_SDK_ROOT/lib/x86_64-linux-clang/libQnnHtp.so \
    --model $out/model_libs/x86_64-linux-clang/lib$m.so \
    --output_dir $out/binary --binary_file $m \
    --config_file $out/config-$m/htp_backend_extensions.json
  ls -la $out/binary/$m.bin
done
echo "== done $(date +%T)"

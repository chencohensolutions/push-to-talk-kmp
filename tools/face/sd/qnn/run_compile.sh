#!/bin/bash
# run_compile.sh [CALIB=1] <soc> <graph.onnx path inside /face>...   (on the Mac, colima-hexagon running)
docker run --rm --platform linux/amd64 -u $(id -u):$(id -g) -e HOME=/tmp -e CALIB="$CALIB" -e CONV_ARGS="$CONV_ARGS" \
  -v $HOME/Projects/transcriptor-kmp/build/qnn:/workspace -v $HOME/Developer/face-sd-test:/face \
  qairt-build:2.40 bash /face/qnn/compile_face.sh "$@"

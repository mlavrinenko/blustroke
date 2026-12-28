# Keep only the build inputs that also belong in the release source archive.
{ runCommand, fetchgit, sherpa-onnx }:
let
  # Sparse Git fetches avoid TinyASR's model collection and the ONNX test data.
  tinyasr = fetchgit {
    url = "https://github.com/dkaraush/tinyasr.git";
    rev = "39021c5372df3d311c9968583c60331e03ab097b";
    hash = "sha256-hXRFhLkhKt1XOW5/1Q/XeacsGWFr1St7SCYBS+3G9V0=";
    fetchSubmodules = false;
    nonConeMode = true;
    sparseCheckout = [ "/src/" "/include/" "/LICENSE" ];
  };
  ort = fetchgit {
    url = "https://github.com/microsoft/onnxruntime.git";
    tag = "v1.28.2";
    hash = "sha256-0F/Im6pZpu2WYHxtZoT0d/ICTM9QfK9gXHdktlB+NjU=";
    fetchSubmodules = false;
    nonConeMode = true;
    sparseCheckout = [
      "/LICENSE"
      "/include/onnxruntime/core/session/onnxruntime_c_api.h"
      "/include/onnxruntime/core/session/onnxruntime_ep_c_api.h"
      "/include/onnxruntime/core/session/onnxruntime_error_code.h"
      "/include/onnxruntime/core/session/onnxruntime_float16.h"
    ];
  };
in
runCommand "blustroke-android-vendor" { } ''
  mkdir -p "$out"/{sherpa-onnx,onnxruntime,tinyasr}
  cp -r ${sherpa-onnx}/{LICENSE,scripts/export_bpe_vocab.py,sherpa-onnx/kotlin-api} "$out/sherpa-onnx/"
  cp ${ort}/LICENSE "$out/onnxruntime/"
  cp -r ${ort}/include/onnxruntime/core/session "$out/onnxruntime/include"
  cp -r ${tinyasr}/{src,include,LICENSE} "$out/tinyasr/"
  printf 'Blustroke Android and TinyASR: GPL-3.0-or-later\nhttps://github.com/dkaraush/tinyasr/tree/%s\n' \
    '${tinyasr.rev}' > "$out/tinyasr/NOTICE"
''

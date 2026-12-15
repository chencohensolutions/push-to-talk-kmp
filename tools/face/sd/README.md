# Face SD 1.5: building the LiteRT (CPU) and QNN (NPU) model sets

The phone's portrait generator: img2img (strength 0.9) from the grey passport canvas, 6 LCM steps, seed 3, guidance 1.5,
a 50/50 merge of Realistic Vision 5.1 and DisneyPixarCartoon768 with LCM-LoRA fused, IP-Adapter full-face at 1.0 (CLIP
ViT-H image encoder), stored prompt embeddings (no text encoder on the phone), the VAE, then MODNet matting and passport
framing. No ControlNet: looking at the camera comes from FaceTurn turning the photo before it goes on the canvas.

**`litert_pipeline.py` is the step-by-step reference for the Kotlin port.** It covers pre-processing, the scheduler maths,
classifier-free guidance, post-processing, normalisation constants and NCHW layouts. Models, assets and photos are not
in git. The manifests list every runtime file with its size and sha256.

## Files here

| File | What |
|---|---|
| `canvas.py` | The two pipeline inputs, made from the app's head cut-out (RGBA) + its Face Mesh landmarks: `canvas()` (512 passport canvas: grey, neck, t-shirt, head placed with the landmark box 190 px tall centred at (256, 250)) and `ref()` (512 identity crop on light grey with a skin-coloured neck patch). numpy + PIL + scipy. Rebuilt from the test cut-outs it matches the tested inputs within 0.5–1.9/255 mean (landmarks mapped, not re-detected). |
| `litert_pipeline.py` | Reference pipeline: LiteRT Interpreter (XNNPACK) + numpy. Runs from a 512 passport canvas + identity crop. |
| `scheduler.json` | LCM timesteps 859/719/579/439/299/159, alphas, c_skip/c_out, the formulas. |
| `prompts.json` | The texts behind the stored embeddings (`man`, `woman`, `man_glasses`, `woman_glasses`, `person`). |
| `manifests/litert_manifest.json`, `manifests/qnn_manifest.json` | Runtime files, bytes, sha256, model inputs/outputs. |
| `prep_weights.py` | Step 1: merged UNet + LCM-LoRA, int8 weight copies, VAE, image encoder. |
| `onnx/` | Step 2: `ref_capture.py` records a reference run (noise tensors, UNet inputs); `export.py` builds the PyTorch wrappers (UNet with IP-Adapter baked in, image encoder + IP projection, VAE encoder/decoder) and exports them to ONNX opset 17 (the QNN input); `assets.py` writes the prompt embeddings, `ip_uncond`, noise and `scheduler.json`; `calib_capture.py` collects calibration inputs. |
| `litert/` | Step 3a: `convert.py` (litert-torch 0.10 → .tflite, then ai-edge-quantizer 0.10.1: `quantdyn` for UNet/image encoder, `quant16` for the VAE); `modnet_convert.py` (MODNet ONNX → onnx2torch → .tflite); `verify_litert.py`; `make_manifest.py`. |
| `qnn/` | Step 3b: `make_calib.py` (raw calibration lists), `compile_face.sh` + `run_compile.sh` (QAIRT in Docker), `qnn_dev.py` + `dev_pipeline.py` (run the binaries on the phone with qnn-net-run). |

The scripts assume the Mac layout they were written in (`~/Developer/face-sd-test/{slim,onnx,litert,qnn,batch}`), and
`ref_capture.py`/`calib_capture.py` read the test portraits from `batch/`. Copy them there, or adjust the paths, to rebuild.

## Which prompt

The stored embeddings are `person`, `man`, `woman`, `man_glasses` and `woman_glasses`.
- **`person` is the tested default.** The p1..p4 results and every number below use it, and it is fine on its own:
  identity comes from the IP-Adapter reference, which already carries gender, hair and glasses.
- The gendered variants differ from `person` only in the description ("a man", "a woman wearing glasses", ...), and their
  negative prompts add "hat" (and "glasses" when the person has none). They were used in calibration runs but haven't
  been compared side by side yet. If the app knows gender and glasses (glasses can come from the segmenter's
  accessories class), pick the matching one. Otherwise use `person`.

## Rebuild

1. `python prep_weights.py` (torch + diffusers venv).
2. `onnx/`: `ref_capture.py`, then `export.py unet image_encoder vae check`, then `assets.py text rest`, then
   `calib_capture.py`.
3. **LiteRT** (venv: `uv venv --python 3.11`; `litert-torch==0.10.0`, diffusers, transformers, onnx2torch, onnxsim):
   - `convert.py vae_encoder vae_decoder image_encoder unet`
   - `convert.py quantdyn unet image_encoder`
   - `convert.py quant16 vae_encoder vae_decoder`
   - `modnet_convert.py`
   - then copy into `models/` as the manifest names them, and run `verify_litert.py` and `make_manifest.py litert`.
4. **QNN** (QAIRT 2.40.0.251030 in transcriptor-kmp's `qairt-build:2.40` image on Colima `hexagon`, as in
   transcriptor-kmp `docs/npu-build.md`): `make_calib.py`, then
   `run_compile.sh SM8750 /face/onnx/work/fp32/vae/vae_encoder.onnx /face/onnx/work/fp32/vae/vae_decoder.onnx /face/onnx/modnet/modnet.onnx`
   (float16), then `CALIB=1 run_compile.sh SM8750 /face/onnx/work/fp32/image_encoder/image_encoder.onnx /face/onnx/work/fp32/unet/unet.onnx`
   (w8a16). The UNet takes about 30 min, most of it calibration, and needs about 15 GB in the VM.

## Versions

- LiteRT set: litert-torch 0.10.0, ai-edge-quantizer 0.10.1 (patched at run time for >32 MB per-channel Conv weights;
  see `convert.py`), ai-edge-litert 2.3.0 for the checks. Plain builtin ops, XNNPACK CPU.
- QNN set: QAIRT 2.40.0.251030, SM8750 (Hexagon v79). The 2.52 runtime the app ships loads 2.40 context binaries.

## QNN graphs (one graph per context binary; IO float32, NCHW, layout and datatype preserved)

| Binary | Graph | Inputs (in order) | Outputs |
|---|---|---|---|
| `unet.bin` (w8a16) | `unet` | `sample` [1,4,64,64], `timestep` [1], `text_embeds` [1,77,768], `ip_tokens` [1,257,768] | `noise_pred` [1,4,64,64] |
| `image_encoder.bin` (w8a16) | `image_encoder` | `pixel_values` [1,3,224,224] | `ip_tokens` [1,257,768] |
| `vae_encoder.bin` (fp16) | `vae_encoder` | `image` [1,3,512,512] | `mean` [1,4,64,64], `std` [1,4,64,64] |
| `vae_decoder.bin` (fp16) | `vae_decoder` | `latents` [1,4,64,64] | `image` [1,3,512,512] |
| `modnet.bin` (fp16) | `modnet` | `input` [1,3,512,512] | `output` [1,1,512,512] |

The LiteRT models take the same tensors in the same order; their names in the .tflite are
`serving_default_args_N` / `serving_default_output_N_output` (see the LiteRT manifest).

## Results so far (Mac, p1..p4 against the slim int8 MPS results)

- **LiteRT, dynamic int8 UNet + image encoder:** same faces. Face-sim averages 0.786 against 0.765; pixel diff is 9–15/255 (texture and background tint). About 22 s per portrait on the M5. Peak RAM: UNet 3.0 GB, image encoder 1.3 GB, VAE decoder 2.0 GB. Load one model at a time.
- **LiteRT, weight-only int8:** within 2/255 of slim, but XNNPACK unpacks the weights to fp32, so the UNet alone peaks at 9.2 GB. Not used.
- **QNN on the S25:** VAE encoder, VAE decoder and MODNet match the CPU (decoder 0.03/255). The UNet and image encoder are not yet checked on the device.

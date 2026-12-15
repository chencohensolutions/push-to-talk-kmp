"""LiteRT (.tflite) CPU set of the face pipeline, from the same PyTorch modules as the ONNX export (onnx/export.py wrappers):
litert-torch 0.10 converts the float32 module, then ai-edge-quantizer stores Conv/FC weights int8 (symmetric, per channel,
explicit DEQUANTIZE, float compute) for the UNet and the image encoder; the VAE and MODNet stay float (VAE weights fp16).
IO is the same as the ONNX graphs (NCHW, float32). Run with ~/Developer/face-sd-test/venv-litert.
Usage: python convert.py vae_decoder|vae_encoder|image_encoder|unet ...  then  python convert.py quant unet image_encoder"""
import sys, os, types, json
import numpy as np, torch

H = os.path.dirname(os.path.abspath(__file__)); O = os.path.join(os.path.dirname(H), "onnx")   # export.py (the shared PyTorch wrappers); W = H + "/work"
os.makedirs(W, exist_ok=True)
M = os.path.expanduser("~/Developer/face-sd-test/slim")
sys.path.insert(0, O)


import export as EX
torch.set_grad_enabled(False)


def convert(name, model, args):
    import litert_torch
    out = f"{W}/{name}_f32.tflite"
    m = litert_torch.convert(model.eval(), args)
    m.export(out)
    print("converted", out, os.path.getsize(out), flush=True)
    return out


def check(name, path, args, ref_fn):
    from ai_edge_litert.interpreter import Interpreter
    it = Interpreter(model_path=path, num_threads=8); it.allocate_tensors()
    ins = it.get_input_details(); outs = it.get_output_details()
    for d, a in zip(ins, args): it.set_tensor(d["index"], a.numpy())
    it.invoke()
    got = [it.get_tensor(d["index"]) for d in outs]
    ref = ref_fn()
    ref = ref if isinstance(ref, (tuple, list)) else [ref]
    for g, r in zip(got, ref):
        r = r.numpy(); print(name, "tflite vs torch: max abs", float(np.abs(g - r).max()), "rel", float(np.abs(g - r).mean() / np.abs(r).mean()))
    print(name, "inputs", [(d["name"], list(d["shape"])) for d in ins], "outputs", [(d["name"], list(d["shape"])) for d in outs])


def do(name):
    r = torch.Generator().manual_seed(0)
    if name in ("vae_encoder", "vae_decoder"):
        vae = EX.load_vae()
        if name == "vae_encoder": mod, args = EX.VaeEnc(vae), (torch.rand(1, 3, 512, 512, generator=r) * 2 - 1,)
        else: mod, args = EX.VaeDec(vae), (torch.randn(1, 4, 64, 64, generator=r),)
    elif name == "image_encoder":
        _, proj = EX.load_unet(); mod = EX.load_image_encoder(proj); args = (torch.randn(1, 3, 224, 224, generator=r),)
    elif name == "unet":
        unet, _ = EX.load_unet(); mod = EX.UNetIP(unet)
        args = (torch.randn(1, 4, 64, 64, generator=r), torch.tensor([859.0]), torch.randn(1, 77, 768, generator=r),
                torch.randn(1, 257, 768, generator=r))
    p = convert(name, mod, args)
    check(name, p, args, lambda: mod(*args))


OPS = ["CONV_2D", "FULLY_CONNECTED", "BATCH_MATMUL", "DEPTHWISE_CONV_2D"]
RECIPE = [{"regex": ".*", "operation": op, "algorithm_key": "min_max_uniform_quantize",
           "op_config": {"weight_tensor_config": {"num_bits": 8, "symmetric": True, "granularity": "CHANNELWISE", "dtype": "INT"},
                         "compute_precision": "FLOAT", "explicit_dequantize": True, "skip_checks": False, "min_weight_elements": 1024}}
          for op in OPS]


RECIPE16 = [{"regex": ".*", "operation": op, "algorithm_key": "float_casting",
             "op_config": {"weight_tensor_config": {"num_bits": 16, "dtype": "FLOAT"}, "compute_precision": "FLOAT",
                           "explicit_dequantize": True, "skip_checks": False, "min_weight_elements": 1024}}
            for op in ["CONV_2D", "FULLY_CONNECTED", "DEPTHWISE_CONV_2D"]]


def quant16(name):
    """fp16 weights (the VAE's weights were fp16 to begin with), float32 compute"""
    from ai_edge_quantizer import quantizer
    q = quantizer.Quantizer(f"{W}/{name}_f32.tflite"); q.load_quantization_recipe(RECIPE16)
    out = f"{W}/{name}_f16w.tflite"; q.quantize().export_model(out, overwrite=True)
    print("fp16 weights", out, os.path.getsize(out), flush=True)


RECIPE_DYN = [{"regex": ".*", "operation": op, "algorithm_key": "min_max_uniform_quantize",
               "op_config": {"weight_tensor_config": {"num_bits": 8, "symmetric": True, "granularity": "CHANNELWISE", "dtype": "INT"},
                             "compute_precision": "INTEGER", "explicit_dequantize": False, "skip_checks": False,
                             "min_weight_elements": 1024}}
              for op in ["CONV_2D", "FULLY_CONNECTED", "DEPTHWISE_CONV_2D"]]


def quantdyn(name):
    """dynamic-range int8: int8 weights used directly by XNNPACK's int8 kernels, activations quantised per row at run time"""
    from ai_edge_quantizer import quantizer
    import inspect, ai_edge_quantizer.algorithms.uniform_quantize.uniform_quantize_tensor as U
    src = inspect.getsource(U.uniform_quantize).replace("tensor_data.nbytes > 32 * 1024 * 1024", "False")
    exec(compile(src, U.__file__, "exec"), U.__dict__)
    q = quantizer.Quantizer(f"{W}/{name}_f32.tflite"); q.load_quantization_recipe(RECIPE_DYN)
    out = f"{W}/{name}_dyn8.tflite"; q.quantize().export_model(out, overwrite=True)
    print("dynamic int8", out, os.path.getsize(out), flush=True)


def _cfg(dynamic):
    return {"weight_tensor_config": {"num_bits": 8, "symmetric": True, "granularity": "CHANNELWISE", "dtype": "INT"},
            "compute_precision": "INTEGER" if dynamic else "FLOAT", "explicit_dequantize": not dynamic, "skip_checks": False,
            "min_weight_elements": 1024}


def quantmix(name, dyn_ops):
    """dynamic int8 for the ops in dyn_ops (comma list), weight-only int8 for the other Conv/FC ops"""
    from ai_edge_quantizer import quantizer
    import inspect, ai_edge_quantizer.algorithms.uniform_quantize.uniform_quantize_tensor as U
    src = inspect.getsource(U.uniform_quantize).replace("tensor_data.nbytes > 32 * 1024 * 1024", "False")
    exec(compile(src, U.__file__, "exec"), U.__dict__)
    dyn = dyn_ops.split(",")
    rec = [{"regex": ".*", "operation": op, "algorithm_key": "min_max_uniform_quantize", "op_config": _cfg(op in dyn)}
           for op in ["CONV_2D", "FULLY_CONNECTED", "DEPTHWISE_CONV_2D"]]
    q = quantizer.Quantizer(f"{W}/{name}_f32.tflite"); q.load_quantization_recipe(rec)
    out = f"{W}/{name}_mix_{'_'.join(d.lower() for d in dyn)}.tflite"; q.quantize().export_model(out, overwrite=True)
    print("mixed", out, os.path.getsize(out), flush=True)


def quantkeep(name, keep_regex, tag):
    """dynamic int8 everywhere, except weight-only int8 for ops whose tensor names match keep_regex (later entries win)"""
    from ai_edge_quantizer import quantizer
    import inspect, ai_edge_quantizer.algorithms.uniform_quantize.uniform_quantize_tensor as U
    src = inspect.getsource(U.uniform_quantize).replace("tensor_data.nbytes > 32 * 1024 * 1024", "False")
    exec(compile(src, U.__file__, "exec"), U.__dict__)
    ops = ["CONV_2D", "FULLY_CONNECTED", "DEPTHWISE_CONV_2D"]
    rec = [{"regex": ".*", "operation": op, "algorithm_key": "min_max_uniform_quantize", "op_config": _cfg(True)} for op in ops]
    rec += [{"regex": keep_regex, "operation": op, "algorithm_key": "min_max_uniform_quantize", "op_config": _cfg(False)} for op in ops]
    q = quantizer.Quantizer(f"{W}/{name}_f32.tflite"); q.load_quantization_recipe(rec)
    out = f"{W}/{name}_keep_{tag}.tflite"; q.quantize().export_model(out, overwrite=True)
    print("keep", out, os.path.getsize(out), flush=True)


def quant(name):
    from ai_edge_quantizer import quantizer
    # ai-edge-quantizer 0.10.1 quantises tensors > 32 MB in chunks of the last axis, which breaks per-output-channel
    # Conv weights (scales [O,1,1,1]); the UNet's 1280x3x3x1280 convs hit it. Quantise those in one go instead.
    import inspect, ai_edge_quantizer.algorithms.uniform_quantize.uniform_quantize_tensor as U
    src = inspect.getsource(U.uniform_quantize).replace("tensor_data.nbytes > 32 * 1024 * 1024", "False")
    exec(compile(src, U.__file__, "exec"), U.__dict__)
    q = quantizer.Quantizer(f"{W}/{name}_f32.tflite"); q.load_quantization_recipe(RECIPE)
    res = q.quantize(); out = f"{W}/{name}_int8.tflite"; res.export_model(out, overwrite=True)
    print("quantized", out, os.path.getsize(out), flush=True)


if __name__ == "__main__":
    a = sys.argv[1:]
    if a[0] == "quant":
        for n in a[1:]: quant(n)
    elif a[0] == "quantkeep":
        quantkeep(a[1], a[2], a[3])
    elif a[0] == "quantmix":
        quantmix(a[1], a[2])
    elif a[0] == "quantdyn":
        for n in a[1:]: quantdyn(n)
    elif a[0] == "quant16":
        for n in a[1:]: quant16(n)
    else:
        for n in a: do(n)

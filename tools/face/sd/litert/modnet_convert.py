"""MODNet .tflite: the (fixed-shape, opset 17) MODNet ONNX -> onnxsim -> PyTorch with onnx2torch -> litert-torch, float32. Checked
against the ONNX output saved by the ONNX venv (work/modnet_ref.npz)."""
import torch, onnx, numpy as np, litert_torch
from onnx2torch import convert
m = convert(onnx.load('work/modnet_sim.onnx')).eval()
# onnx2torch's Reshape / Expand read their shape tensor at run time (data-dependent for torch.export). The input shape is
# fixed, so record every node's output shape once and make those ops static.
from torch.fx.passes.shape_prop import ShapeProp
from onnx2torch.node_converters.reshape import OnnxReshape
from onnx2torch.node_converters.expand import OnnxExpand
ShapeProp(m).propagate(torch.zeros(1, 3, 512, 512))
for n in list(m.graph.nodes):
    if n.op == 'call_module' and isinstance(m.get_submodule(n.target), (OnnxReshape, OnnxExpand)):
        shp = tuple(n.meta['tensor_meta'].shape)
        if isinstance(m.get_submodule(n.target), OnnxExpand):     # the one Expand feeds a Mul, which broadcasts anyway
            n.replace_all_uses_with(n.args[0]); m.graph.erase_node(n); continue
        with m.graph.inserting_after(n):
            r = m.graph.call_function(torch.reshape, (n.args[0], shp))
        n.replace_all_uses_with(r); m.graph.erase_node(n)
    elif n.op == 'call_module' and type(m.get_submodule(n.target)).__name__ == 'OnnxResize':
        assert m.get_submodule(n.target).onnx_mode == 'linear'      # all 8 Resizes: linear, pytorch_half_pixel
        with m.graph.inserting_after(n):
            r = m.graph.call_function(torch.nn.functional.interpolate, (n.args[0],),
                                      dict(size=tuple(n.meta['tensor_meta'].shape[2:]), mode='bilinear', align_corners=False))
        n.replace_all_uses_with(r); m.graph.erase_node(n)
    elif n.op == 'call_module' and type(m.get_submodule(n.target)).__name__ == 'OnnxSlice':
        from onnx2torch.node_converters.slice import _get_slices, _do_slice
        c = [eval('m.' + a.target) if a is not None else None for a in n.args[1:]]
        flip, pos, neg = _get_slices(*c, *([None] * (4 - len(c))))
        iv = lambda v: None if v is None else int(v)
        fx = lambda L: [slice(iv(q.start), iv(q.stop), iv(q.step)) if isinstance(q, slice) else q for q in L] if L else L
        flip, pos, neg = [int(d) for d in flip] if flip else flip, fx(pos), fx(neg)
        with m.graph.inserting_after(n):
            r = m.graph.call_function(_do_slice, (n.args[0], flip, tuple(pos) if pos else pos, tuple(neg) if neg else neg))
        n.replace_all_uses_with(r); m.graph.erase_node(n)
m.graph.eliminate_dead_code()
m.graph.lint(); m.recompile()
d = np.load('work/modnet_ref.npz'); x = torch.from_numpy(d['x'])
with torch.no_grad(): y = m(x)
print('torch vs onnx', float(np.abs(y.numpy() - d['y']).max()))
e = litert_torch.convert(m, (x,)); e.export('work/modnet_f32.tflite')
from ai_edge_litert.interpreter import Interpreter
it = Interpreter(model_path='work/modnet_f32.tflite'); it.allocate_tensors()
it.set_tensor(it.get_input_details()[0]['index'], d['x']); it.invoke()
o = it.get_tensor(it.get_output_details()[0]['index'])
print('tflite vs onnx max', float(np.abs(o - d['y']).max()), 'mean', float(np.abs(o - d['y']).mean()), o.shape)

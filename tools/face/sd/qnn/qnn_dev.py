"""Run a QNN context binary on the phone (adb, qnn-net-run, HTP backend) with numpy inputs; returns numpy outputs.
Files live in /data/local/tmp/faceqnn (bin/qnn-net-run, lib/ QAIRT 2.40 libs, <graph>.bin)."""
import os, subprocess, time, tempfile, shutil
import numpy as np

D = "/data/local/tmp/faceqnn"


def sh(cmd, check=True):
    r = subprocess.run(["adb", "shell", cmd], capture_output=True, text=True)
    if check and r.returncode: raise RuntimeError(r.stdout[-2000:] + r.stderr[-2000:])
    return r.stdout


def run(graph, samples, outputs, out_shapes):
    """samples: list of dicts name->array (ordered as the graph inputs). Returns (list of dicts name->array, seconds)."""
    tmp = tempfile.mkdtemp(); lines = []
    for i, s in enumerate(samples):
        fs = []
        for k, v in s.items():
            f = f"{i}_{k}.raw"; np.ascontiguousarray(v, np.float32).tofile(f"{tmp}/{f}"); fs.append(f"{k}:={D}/in/{f}")
        lines.append(" ".join(fs))
    open(f"{tmp}/list.txt", "w").write("\n".join(lines) + "\n")
    sh(f"rm -rf {D}/in/* {D}/out")
    subprocess.run(["adb", "push", "--sync", *[f"{tmp}/{f}" for f in os.listdir(tmp)], f"{D}/in/"], check=True, capture_output=True)
    t = time.time()
    log = sh(f"cd {D} && LD_LIBRARY_PATH={D}/lib ADSP_LIBRARY_PATH={D}/lib ./bin/qnn-net-run --backend {D}/lib/libQnnHtp.so "
             f"--retrieve_context {D}/{graph}.bin --input_list {D}/in/list.txt --output_dir {D}/out "
             f"--use_native_input_files --use_native_output_files --perf_profile burst 2>&1")
    el = time.time() - t
    res = []
    for i in range(len(samples)):
        o = {}
        for n, shp in zip(outputs, out_shapes):
            p = f"{tmp}/o_{i}_{n}.raw"
            subprocess.run(["adb", "pull", f"{D}/out/Result_{i}/{n}.raw", p], check=True, capture_output=True)
            o[n] = np.fromfile(p, np.float32).reshape(shp)
        res.append(o)
    shutil.rmtree(tmp)
    return res, el, log

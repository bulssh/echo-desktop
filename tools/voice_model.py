"""Makes app/resources/common/voice/sounds.int8.onnx from the model published by its authors.

  pip install numpy onnx onnxruntime
  python tools/voice_model.py checkpoint_Baseline sounds.int8.onnx

checkpoint_Baseline comes from https://github.com/jhuang448/LyricsAlignment-Multilingual (MIT licence).
The network is written again in ONNX from its weights, without PyTorch. See docs/PAROLES.md.
"""
import _codecs
import os
import pickle
import sys
import tempfile
import zipfile
from collections import OrderedDict

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper
from onnxruntime.quantization import QuantType, quantize_dynamic

HIDDEN = 256
STORAGES = {"FloatStorage": np.float32, "LongStorage": np.int64, "IntStorage": np.int32, "DoubleStorage": np.float64}


def load(path):
    """Weights of a PyTorch file; anything else than numbers is refused."""
    archive = zipfile.ZipFile(path)
    root = archive.namelist()[0].split("/")[0]

    def tensor(storage, offset, size, stride, *_):
        if not size:
            return storage[offset]
        return np.lib.stride_tricks.as_strided(storage[offset:], size, [s * storage.itemsize for s in stride]).copy()

    allowed = {("collections", "OrderedDict"): OrderedDict, ("torch._utils", "_rebuild_tensor_v2"): tensor,
               ("numpy", "dtype"): np.dtype, ("_codecs", "encode"): _codecs.encode}

    class Reader(pickle.Unpickler):
        def find_class(self, module, name):
            if module == "torch" and name in STORAGES:
                return name
            if name == "scalar" and module.startswith("numpy"):
                return lambda kind, data: np.frombuffer(data, kind)[0]
            return allowed[(module, name)]

        def persistent_load(self, item):
            return np.frombuffer(archive.read(f"{root}/data/{item[2]}"), STORAGES[item[1]])

    return Reader(archive.open(root + "/data.pkl")).load()["model_state_dict"]


def build(weights):
    nodes, constants = [], []

    def const(name, value):
        constants.append(numpy_helper.from_array(np.asarray(value), name))
        return name

    def weight(name):
        return const(name, weights[name].astype(np.float32))

    def op(kind, inputs, output, **options):
        nodes.append(helper.make_node(kind, inputs, [output], **options))
        return output

    def conv(x, name, out):
        return op("Conv", [x, weight(name + ".weight"), weight(name + ".bias")], out, pads=[1, 1, 1, 1])

    def norm(x, name, out):
        op("Transpose", [x], out + "_t", perm=[0, 1, 3, 2])
        op("LayerNormalization", [out + "_t", weight(name + ".weight"), weight(name + ".bias")], out + "_n", axis=-1, epsilon=1e-5)
        op("Gelu", [out + "_n"], out + "_g")
        return op("Transpose", [out + "_g"], out, perm=[0, 1, 3, 2])

    def lstm(number, x, out):
        name = f"bilstm.{number}.BiLSTM."

        def gates(value):  # PyTorch: input, forget, cell, output. ONNX: input, output, forget, cell.
            return np.concatenate([value[g * HIDDEN:(g + 1) * HIDDEN] for g in (0, 3, 1, 2)])

        ways = ("", "_reverse")
        w = np.stack([gates(weights[name + "weight_ih_l0" + d]) for d in ways]).astype(np.float32)
        r = np.stack([gates(weights[name + "weight_hh_l0" + d]) for d in ways]).astype(np.float32)
        b = np.stack([np.concatenate([gates(weights[name + k + d]) for k in ("bias_ih_l0", "bias_hh_l0")]) for d in ways]).astype(np.float32)
        return op("LSTM", [x, const(name + "W", w), const(name + "R", r), const(name + "B", b)], out, hidden_size=HIDDEN, direction="bidirectional")

    conv("mel", "cnn_layers.0", "a")
    op("Relu", ["a"], "b")
    residual = "rescnn_layers.0."
    conv(norm("b", residual + "layer_norm1.layer_norm", "c"), residual + "cnn1", "d")
    conv(norm("d", residual + "layer_norm2.layer_norm", "e"), residual + "cnn2", "f")
    op("Add", ["f", "b"], "g")
    op("MaxPool", ["g"], "h", kernel_shape=[2, 3], strides=[2, 3])
    op("Reshape", ["h", const("flat", np.array([1, 2048, -1]))], "i")
    op("Transpose", ["i"], "j", perm=[2, 0, 1])
    op("MatMul", ["j", const("connected", weights["fully_connected.weight"].T.astype(np.float32))], "k")
    op("Add", ["k", weight("fully_connected.bias")], "l")
    # The authors' second and third layers see the moments as a batch, not as a sequence: kept as it was trained.
    row = const("row", np.array([1, -1, 2 * HIDDEN]))
    op("Reshape", [lstm(0, "l", "m"), row], "n")
    op("Transpose", [lstm(1, "n", "o")], "p", perm=[0, 2, 1, 3])
    op("Reshape", ["p", row], "q")
    op("Transpose", [lstm(2, "q", "r")], "s", perm=[0, 2, 1, 3])
    op("Reshape", ["s", const("table", np.array([-1, 2 * HIDDEN]))], "t")
    op("MatMul", ["t", const("classes", weights["classifier.0.weight"].T.astype(np.float32))], "u")
    op("Add", ["u", weight("classifier.0.bias")], "v")
    op("LogSoftmax", ["v"], "logp", axis=1)
    graph = helper.make_graph(
        nodes, "sounds", [helper.make_tensor_value_info("mel", TensorProto.FLOAT, [1, 1, 128, "t"])],
        [helper.make_tensor_value_info("logp", TensorProto.FLOAT, ["f", 72])], constants)
    model = helper.make_model(graph, opset_imports=[helper.make_opsetid("", 20)], ir_version=9)
    onnx.checker.check_model(model)
    return model


if __name__ == "__main__":
    source, target = sys.argv[1:]
    with tempfile.TemporaryDirectory() as folder:
        full = os.path.join(folder, "full.onnx")
        onnx.save(build(load(source)), full)
        quantize_dynamic(full, target, weight_type=QuantType.QInt8, op_types_to_quantize=["MatMul", "LSTM"])

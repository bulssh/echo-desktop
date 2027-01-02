"""Writes the graphs that run the translation models of Firefox (Marian, 8 bits) with ONNX Runtime.

The weights are not in the graphs: Echo takes them from the file of the model (see MarianModel.kt).
python translation_graph.py <folder> ; needs onnx.
"""
import sys
import numpy as np
import onnx
from onnx import TensorProto as T, helper as h, numpy_helper as nh

VOCABULARY, HEADS = 32000, 8


class Graph:
    def __init__(self, width, ffn):
        self.width, self.ffn = width, ffn
        self.nodes, self.values, self.count = [], {}, 0

    def op(self, kind, *inputs, outputs=1, domain="", **attributes):
        self.count += 1
        names = [f"t{self.count}_{i}" for i in range(outputs)]
        self.nodes.append(h.make_node(kind, list(inputs), names, domain=domain, **attributes))
        return names[0] if outputs == 1 else names

    def const(self, value, kind=np.float32):
        value = np.asarray(value, kind)
        name = f"c_{value.dtype}_{'_'.join(map(str, value.shape))}_{'_'.join(map(str, value.ravel()))}"
        self.values[name] = nh.from_array(value, name)
        return name

    def weight(self, name, shape, kind=T.FLOAT):
        """Given by Echo when the session opens: declared as if it were in another file."""
        if name not in self.values:
            t = T(name=name, data_type=kind, dims=shape, data_location=T.EXTERNAL)
            t.external_data.add(key="location", value="model")
            self.values[name] = t
        return name

    def linear(self, x, name, rows, columns, bias=None):
        scale, zero = self.weight(name + "_scale", []), self.const(128, np.uint8)
        out = self.op("DynamicQuantizeMatMul", x, self.weight(name, [rows, columns], T.UINT8), scale, zero, domain="com.microsoft")
        return self.op("Add", out, self.weight(bias, [1, columns])) if bias else out

    def norm(self, x, name):
        last = self.const([-1], np.int64)
        y = self.op("Sub", x, self.op("ReduceMean", x, last, keepdims=1))
        deviation = self.op("Sqrt", self.op("Add", self.op("ReduceMean", self.op("Mul", y, y), last, keepdims=1), self.const(1e-9)))
        y = self.op("Mul", self.op("Div", y, deviation), self.weight(name + "_scale", [1, self.width]))
        return self.op("Add", y, self.weight(name + "_bias", [1, self.width]))

    def split(self, x):
        """[time, width] to [heads, time, width / heads]."""
        x = self.op("Reshape", x, self.const([-1, HEADS, self.width // HEADS], np.int64))
        return self.op("Transpose", x, perm=[1, 0, 2])

    def part(self, x, prefix, which):
        return self.split(self.linear(x, f"{prefix}_W{which}", self.width, self.width, f"{prefix}_b{which}"))

    def attention(self, x, prefix, keys, values):
        q = self.part(x, prefix, "q")
        scores = self.op("MatMul", q, self.op("Transpose", keys, perm=[0, 2, 1]))
        scores = self.op("Softmax", self.op("Mul", scores, self.const((self.width / HEADS) ** -0.5)), axis=-1)
        out = self.op("Transpose", self.op("MatMul", scores, values), perm=[1, 0, 2])
        out = self.op("Reshape", out, self.const([-1, self.width], np.int64))
        out = self.linear(out, f"{prefix}_Wo", self.width, self.width, f"{prefix}_bo")
        return self.norm(self.op("Add", x, out), f"{prefix}_Wo_ln")

    def feed(self, x, prefix):
        y = self.op("Relu", self.linear(x, f"{prefix}_W1", self.width, self.ffn, f"{prefix}_b1"))
        y = self.linear(y, f"{prefix}_W2", self.ffn, self.width, f"{prefix}_b2")
        return self.norm(self.op("Add", x, y), f"{prefix}_ffn_ln")

    def words(self, ids):
        rows = self.op("Gather", self.weight("Words", [VOCABULARY, self.width], T.UINT8), ids)
        rows = self.op("DequantizeLinear", rows, self.weight("Words_scale", []), self.const(128, np.uint8))
        return self.op("Mul", rows, self.const(self.width ** 0.5))

    def positions(self, at):
        half = self.width // 2
        steps = self.op("Mul", self.op("Unsqueeze", at, self.const([1], np.int64)), self.const([10000 ** (-np.arange(half) / (half - 1))]))
        return self.op("Concat", self.op("Sin", steps), self.op("Cos", steps), axis=1)

    def save(self, path, inputs, outputs):
        for name, got in outputs:
            self.nodes.append(h.make_node("Identity", [got], [name]))
        info = lambda name, kind: h.make_tensor_value_info(name, kind, None)
        graph = h.make_graph(self.nodes, "translation", [h.make_tensor_value_info(n, k, s) for n, k, s in inputs],
                             [info(n, T.FLOAT if n != "word" else T.INT64) for n, _ in outputs], list(self.values.values()))
        model = h.make_model(graph, opset_imports=[h.make_opsetid("", 18), h.make_opsetid("com.microsoft", 1)], ir_version=9)
        onnx.save(model, path)
        with open(path.replace(".onnx", ".txt"), "w", newline="\n") as names:
            names.write("\n".join(n for n, v in self.values.items() if v.data_location == T.EXTERNAL) + "\n")


def reader(path, width, ffn, layers, writers):
    g = Graph(width, ffn)
    x = g.op("Add", g.words("ids"), g.positions("at"))
    for l in range(1, layers + 1):
        p = f"encoder_l{l}"
        x = g.attention(x, f"{p}_self", g.part(x, f"{p}_self", "k"), g.part(x, f"{p}_self", "v"))
        x = g.feed(x, f"{p}_ffn")
    outputs = []
    for l in range(1, writers + 1):
        for which in "kv":
            outputs.append((f"{which}{l}", g.part(x, f"decoder_l{l}_context", which)))
    g.save(path, [("ids", T.INT64, ["time"]), ("at", T.FLOAT, ["time"])], outputs)


def writer(path, width, ffn, layers):
    """One word after the other; [first] is 0 for the first one, which follows nothing."""
    g = Graph(width, ffn)
    x = g.op("Add", g.op("Mul", g.words("ids"), "first"), g.positions("at"))
    outputs = []
    for l in range(1, layers + 1):
        p = f"decoder_l{l}"
        forget = g.op("Sigmoid", g.linear(x, f"{p}_rnn_Wf", width, width, f"{p}_rnn_bf"))
        new = g.op("Mul", g.op("Sub", g.const(1), forget), g.linear(x, f"{p}_rnn_W", width, width))
        state = g.op("Add", g.op("Mul", forget, f"state{l}"), new)
        outputs.append((f"next{l}", state))
        x = g.norm(g.op("Add", x, g.op("Relu", state)), f"{p}_rnn_ffn_ln")
        x = g.attention(x, f"{p}_context", f"k{l}", f"v{l}")
        x = g.feed(x, f"{p}_ffn")
    # The words again, turned: the score of each.
    scores = g.op("DynamicQuantizeMatMul", x, g.weight("WordsTurned", [width, VOCABULARY], T.UINT8), g.weight("Words_scale", []), g.const(128, np.uint8), domain="com.microsoft")
    scores = g.op("Add", scores, g.weight("decoder_ff_logit_out_b", [1, VOCABULARY]))
    outputs.append(("word", g.op("ArgMax", scores, axis=1, keepdims=0)))
    inputs = [("ids", T.INT64, [1]), ("at", T.FLOAT, [1]), ("first", T.FLOAT, [])]
    for l in range(1, layers + 1):
        inputs += [(f"state{l}", T.FLOAT, [1, width]), (f"k{l}", T.FLOAT, [HEADS, "time", width // HEADS]), (f"v{l}", T.FLOAT, [HEADS, "time", width // HEADS])]
    g.save(path, inputs, outputs)


if __name__ == "__main__":
    out = sys.argv[1]
    for name, width, ffn, writers in (("base", 384, 1536, 4), ("tiny", 256, 1536, 2)):
        reader(f"{out}/{name}-reader.onnx", width, ffn, 6, writers)
        writer(f"{out}/{name}-writer.onnx", width, ffn, writers)

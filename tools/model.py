#!/usr/bin/env python3
"""Converte o modelo de recorte de pessoas do MediaPipe (Apache 2.0) para o formato que Net.java lê.

Uso: npm pack @mediapipe/selfie_segmentation, extrair, e
     python3 tools/model.py selfie_segmentation.tflite res/raw/person.bin
Precisa de: pip install tflite numpy
"""
import struct, sys
import numpy as np, tflite

b = open(sys.argv[1], 'rb').read()
m = tflite.Model.GetRootAsModel(b, 0)
g = m.Subgraphs(0)
names = {v: k for k, v in tflite.BuiltinOperator.__dict__.items() if not k.startswith('_')}
CONV, DEPTH, RELU, SWISH, ADD, MUL, SIGMOID, POOL, RESIZE, UPCONV = range(10)

const, ops, ids = {}, [], {}

def shape(t): return [int(x) for x in g.Tensors(t).ShapeAsNumpy()]
def tid(t): return ids.setdefault(int(t), len(ids))
def data(t):
    t = const.get(int(t), int(t))
    return np.frombuffer(m.Buffers(g.Tensors(t).Buffer()).DataAsNumpy().tobytes(), dtype='<f2')
def opts(o, cls):
    x = cls(); x.Init(o.BuiltinOptions().Bytes, o.BuiltinOptions().Pos); return x

weights = []; offset = 0
def put(a):
    global offset
    weights.append(a.astype('<f2')); at = offset; offset += a.size; return at

tid(g.Inputs(0))
for i in range(g.OperatorsLength()):
    o = g.Operators(i); c = m.OperatorCodes(o.OpcodeIndex()); n = names[max(c.BuiltinCode(), c.DeprecatedBuiltinCode())]
    ins = [int(x) for x in o.InputsAsNumpy()]; out = int(o.Outputs(0))
    if n == 'DEQUANTIZE': const[out] = ins[0]; continue
    kind, act, rec = None, 0, [0] * 8
    if n in ('CONV_2D', 'DEPTHWISE_CONV_2D'):
        x = opts(o, tflite.Conv2DOptions if n == 'CONV_2D' else tflite.DepthwiseConv2DOptions)
        ws = shape(ins[1])
        assert (x.Padding() == tflite.Padding.SAME or ws[1] == ws[2] == x.StrideW() == 1) and x.StrideW() == x.StrideH() and x.DilationWFactor() == 1, (x.Padding(), ws, x.StrideW())
        kind = CONV if n == 'CONV_2D' else DEPTH; act = x.FusedActivationFunction()
        if kind == DEPTH: assert x.DepthMultiplier() == 1
        rec[:5] = [ws[1], ws[2], x.StrideW(), put(data(ins[1])), put(data(ins[2]))]
    elif n == 'CUSTOM':
        assert c.CustomCode() == b'Convolution2DTransposeBias'
        raw = o.CustomOptionsAsNumpy().tobytes(); pad, sw, sh = struct.unpack('<3i', raw[:12]); assert pad == 1 and sw == sh, (pad, sw, sh)
        ws = shape(ins[1]); kind = UPCONV; rec[:5] = [ws[1], ws[2], sw, put(data(ins[1])), put(data(ins[2]))]
    elif n == 'RESIZE_BILINEAR':
        x = opts(o, tflite.ResizeBilinearOptions); kind = RESIZE; rec[0], rec[1] = int(x.AlignCorners()), int(x.HalfPixelCenters())
    elif n == 'AVERAGE_POOL_2D':
        x = opts(o, tflite.Pool2DOptions); s = shape(ins[0]); assert [x.FilterHeight(), x.FilterWidth()] == s[1:3], 'só médias globais'; kind = POOL
    else:
        kind = {'RELU': RELU, 'HARD_SWISH': SWISH, 'ADD': ADD, 'MUL': MUL, 'LOGISTIC': SIGMOID}[n]
        if n == 'ADD': act = opts(o, tflite.AddOptions).FusedActivationFunction()
        if n == 'MUL': act = opts(o, tflite.MulOptions).FusedActivationFunction()
    assert act == 0, 'ativação fundida por tratar'
    real = [k for k in ins if k in ids]
    s = shape(out)
    ops.append([kind, tid(out), ids[real[0]], ids[real[1]] if len(real) > 1 else -1] + s[1:] + rec)
last = ids[int(g.Outputs(0))]
inp = shape(g.Inputs(0))
w = np.concatenate(weights)
with open(sys.argv[2], 'wb') as f:
    f.write(b'LNET' + struct.pack('<8i', 1, len(ids), len(ops), w.size, inp[1], inp[2], inp[3], last))
    for o in ops: f.write(struct.pack('<15i', *o))
    f.write(w.tobytes())
print(len(ops), 'operações,', len(ids), 'tensores,', w.size, 'pesos;', [o for o in ops if o[0] in (RESIZE, UPCONV)])

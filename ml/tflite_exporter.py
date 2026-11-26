"""
SpectaCare Phase 3 - Pure-Python MobileNetV2 -> TFLite v3 FlatBuffer Exporter

Converts a trained torchvision MobileNetV2 binary classifier into a standard
TFLite (.tflite / TFL3) FlatBuffer file compatible with Android's
org.tensorflow:tensorflow-lite Interpreter.

Features:
- Folds ImageNet channel normalization ((x/255 - mean)/std) directly into the
  stem Conv2d layer so Android passes raw [0..255] RGB floats cleanly.
- Folds every BatchNorm2d layer into its preceding Conv2d weights & biases.
- Uses explicit PAD + Padding.VALID for stride-2 3x3 convolutions so padding
  matches PyTorch's symmetric padding=1 bit-for-bit.
- Includes a FlatBuffer parser & numerical equivalence check against PyTorch.
"""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path

import flatbuffers
import numpy as np
import tflite
import torch
import torch.nn as nn
import torch.nn.functional as F

IMAGENET_MEAN = np.array([0.485, 0.456, 0.406], dtype=np.float32)
IMAGENET_STD = np.array([0.229, 0.224, 0.225], dtype=np.float32)


def fold_conv_bn(
    conv: nn.Conv2d,
    bn: nn.BatchNorm2d | None,
) -> tuple[np.ndarray, np.ndarray]:
    """Fold Conv2d + optional BatchNorm2d into (weight_oihw, bias_o)."""
    weight = conv.weight.detach().cpu().numpy().astype(np.float32)
    if conv.bias is not None:
        bias = conv.bias.detach().cpu().numpy().astype(np.float32)
    else:
        bias = np.zeros(weight.shape[0], dtype=np.float32)

    if bn is None:
        return weight, bias

    gamma = bn.weight.detach().cpu().numpy().astype(np.float32)
    beta = bn.bias.detach().cpu().numpy().astype(np.float32)
    mean = bn.running_mean.detach().cpu().numpy().astype(np.float32)
    var = bn.running_var.detach().cpu().numpy().astype(np.float32)
    eps = float(bn.eps)

    scale = gamma / np.sqrt(var + eps)
    weight = weight * scale[:, None, None, None]
    bias = (bias - mean) * scale + beta
    return weight, bias


def fold_input_normalization(
    weight_oihw: np.ndarray,
    bias_o: np.ndarray,
) -> tuple[np.ndarray, np.ndarray]:
    """Fold x_norm = (x - 255*mean) / (255*std) into the first Conv2d layer."""
    mean_255 = IMAGENET_MEAN * 255.0
    std_255 = IMAGENET_STD * 255.0
    # weight_oihw shape: [O, 3, kH, kW]
    new_weight = weight_oihw / std_255[None, :, None, None]
    bias_shift = np.sum(new_weight * mean_255[None, :, None, None], axis=(1, 2, 3))
    new_bias = bias_o - bias_shift
    return new_weight.astype(np.float32), new_bias.astype(np.float32)


@dataclass
class TensorSpec:
    name: str
    shape: list[int]
    dtype: int
    buffer_idx: int


@dataclass
class OpSpec:
    builtin_code: int
    inputs: list[int]
    outputs: list[int]
    options_type: int = tflite.BuiltinOptions.NONE
    options_kwargs: dict | None = None


class TFLiteGraphBuilder:
    """Minimal FlatBuffer builder for TFLite v3 SubGraphs."""

    def __init__(self) -> None:
        # Buffer 0 in TFLite is always empty.
        self.buffers: list[bytes] = [b""]
        self.tensors: list[TensorSpec] = []
        self.ops: list[OpSpec] = []
        self.op_codes: list[int] = []
        self._op_code_map: dict[int, int] = {}

    def _get_opcode_index(self, builtin_code: int) -> int:
        if builtin_code not in self._op_code_map:
            self._op_code_map[builtin_code] = len(self.op_codes)
            self.op_codes.append(builtin_code)
        return self._op_code_map[builtin_code]

    def add_const_tensor(self, name: str, arr: np.ndarray) -> int:
        if arr.dtype == np.float32:
            ttype = tflite.TensorType.FLOAT32
        elif arr.dtype == np.int32:
            ttype = tflite.TensorType.INT32
        else:
            raise ValueError(f"Unsupported constant dtype: {arr.dtype}")

        buf_idx = len(self.buffers)
        self.buffers.append(np.ascontiguousarray(arr).tobytes())
        t_idx = len(self.tensors)
        self.tensors.append(
            TensorSpec(
                name=name,
                shape=[int(s) for s in arr.shape],
                dtype=ttype,
                buffer_idx=buf_idx,
            )
        )
        return t_idx

    def add_activation_tensor(self, name: str, shape: list[int]) -> int:
        t_idx = len(self.tensors)
        self.tensors.append(
            TensorSpec(
                name=name,
                shape=[int(s) for s in shape],
                dtype=tflite.TensorType.FLOAT32,
                buffer_idx=0,
            )
        )
        return t_idx

    def add_pad(self, x_idx: int, x_shape: list[int], pad_hw: tuple[int, int], name: str) -> tuple[int, list[int]]:
        ph, pw = pad_hw
        paddings = np.array([[0, 0], [ph, ph], [pw, pw], [0, 0]], dtype=np.int32)
        p_idx = self.add_const_tensor(f"{name}_paddings", paddings)
        out_shape = [x_shape[0], x_shape[1] + 2 * ph, x_shape[2] + 2 * pw, x_shape[3]]
        out_idx = self.add_activation_tensor(name, out_shape)
        self._get_opcode_index(tflite.BuiltinOperator.PAD)
        self.ops.append(
            OpSpec(
                builtin_code=tflite.BuiltinOperator.PAD,
                inputs=[x_idx, p_idx],
                outputs=[out_idx],
                options_type=tflite.BuiltinOptions.PadOptions,
                options_kwargs={},
            )
        )
        return out_idx, out_shape

    def add_conv2d(
        self,
        x_idx: int,
        x_shape: list[int],
        weight_oihw: np.ndarray,
        bias_o: np.ndarray,
        stride: int,
        padding: int,
        fused_act: int,
        name: str,
    ) -> tuple[int, list[int]]:
        out_c, in_c, kh, kw = weight_oihw.shape
        if padding == 1 and stride == 2 and kh > 1:
            x_idx, x_shape = self.add_pad(x_idx, x_shape, (1, 1), f"{name}_pad")
            tflite_pad = tflite.Padding.VALID
            out_h = (x_shape[1] - kh) // stride + 1
            out_w = (x_shape[2] - kw) // stride + 1
        elif padding == 0:
            tflite_pad = tflite.Padding.VALID
            out_h = (x_shape[1] - kh) // stride + 1
            out_w = (x_shape[2] - kw) // stride + 1
        else:
            tflite_pad = tflite.Padding.SAME
            out_h = (x_shape[1] + stride - 1) // stride
            out_w = (x_shape[2] + stride - 1) // stride

        # Convert OIHW -> OHWI
        w_ohwi = np.transpose(weight_oihw, (0, 2, 3, 1)).astype(np.float32)
        w_idx = self.add_const_tensor(f"{name}_w", w_ohwi)
        b_idx = self.add_const_tensor(f"{name}_b", bias_o.astype(np.float32))
        out_shape = [x_shape[0], out_h, out_w, out_c]
        out_idx = self.add_activation_tensor(name, out_shape)

        self._get_opcode_index(tflite.BuiltinOperator.CONV_2D)
        self.ops.append(
            OpSpec(
                builtin_code=tflite.BuiltinOperator.CONV_2D,
                inputs=[x_idx, w_idx, b_idx],
                outputs=[out_idx],
                options_type=tflite.BuiltinOptions.Conv2DOptions,
                options_kwargs={
                    "padding": tflite_pad,
                    "stride_w": stride,
                    "stride_h": stride,
                    "fused_act": fused_act,
                },
            )
        )
        return out_idx, out_shape

    def add_depthwise_conv2d(
        self,
        x_idx: int,
        x_shape: list[int],
        weight_o1hw: np.ndarray,
        bias_o: np.ndarray,
        stride: int,
        padding: int,
        fused_act: int,
        name: str,
    ) -> tuple[int, list[int]]:
        out_c, _, kh, kw = weight_o1hw.shape
        if padding == 1 and stride == 2 and kh > 1:
            x_idx, x_shape = self.add_pad(x_idx, x_shape, (1, 1), f"{name}_pad")
            tflite_pad = tflite.Padding.VALID
            out_h = (x_shape[1] - kh) // stride + 1
            out_w = (x_shape[2] - kw) // stride + 1
        elif padding == 0:
            tflite_pad = tflite.Padding.VALID
            out_h = (x_shape[1] - kh) // stride + 1
            out_w = (x_shape[2] - kw) // stride + 1
        else:
            tflite_pad = tflite.Padding.SAME
            out_h = (x_shape[1] + stride - 1) // stride
            out_w = (x_shape[2] + stride - 1) // stride

        # PyTorch depthwise [C, 1, kH, kW] -> TFLite [1, kH, kW, C]
        w_1hwc = np.transpose(weight_o1hw, (1, 2, 3, 0)).astype(np.float32)
        w_idx = self.add_const_tensor(f"{name}_w", w_1hwc)
        b_idx = self.add_const_tensor(f"{name}_b", bias_o.astype(np.float32))
        out_shape = [x_shape[0], out_h, out_w, out_c]
        out_idx = self.add_activation_tensor(name, out_shape)

        self._get_opcode_index(tflite.BuiltinOperator.DEPTHWISE_CONV_2D)
        self.ops.append(
            OpSpec(
                builtin_code=tflite.BuiltinOperator.DEPTHWISE_CONV_2D,
                inputs=[x_idx, w_idx, b_idx],
                outputs=[out_idx],
                options_type=tflite.BuiltinOptions.DepthwiseConv2DOptions,
                options_kwargs={
                    "padding": tflite_pad,
                    "stride_w": stride,
                    "stride_h": stride,
                    "depth_multiplier": 1,
                    "fused_act": fused_act,
                },
            )
        )
        return out_idx, out_shape

    def add_add(self, a_idx: int, b_idx: int, shape: list[int], name: str) -> tuple[int, list[int]]:
        out_idx = self.add_activation_tensor(name, shape)
        self._get_opcode_index(tflite.BuiltinOperator.ADD)
        self.ops.append(
            OpSpec(
                builtin_code=tflite.BuiltinOperator.ADD,
                inputs=[a_idx, b_idx],
                outputs=[out_idx],
                options_type=tflite.BuiltinOptions.AddOptions,
                options_kwargs={"fused_act": tflite.ActivationFunctionType.NONE},
            )
        )
        return out_idx, shape

    def add_mul(self, a_idx: int, b_idx: int, shape: list[int], name: str) -> tuple[int, list[int]]:
        out_idx = self.add_activation_tensor(name, shape)
        self._get_opcode_index(tflite.BuiltinOperator.MUL)
        self.ops.append(
            OpSpec(
                builtin_code=tflite.BuiltinOperator.MUL,
                inputs=[a_idx, b_idx],
                outputs=[out_idx],
                options_type=tflite.BuiltinOptions.MulOptions,
                options_kwargs={"fused_act": tflite.ActivationFunctionType.NONE},
            )
        )
        return out_idx, shape

    def add_global_avg_pool(self, x_idx: int, x_shape: list[int], name: str) -> tuple[int, list[int]]:
        axes_idx = self.add_const_tensor(f"{name}_axes", np.array([1, 2], dtype=np.int32))
        out_shape = [x_shape[0], x_shape[3]]
        out_idx = self.add_activation_tensor(name, out_shape)
        self._get_opcode_index(tflite.BuiltinOperator.MEAN)
        self.ops.append(
            OpSpec(
                builtin_code=tflite.BuiltinOperator.MEAN,
                inputs=[x_idx, axes_idx],
                outputs=[out_idx],
                options_type=tflite.BuiltinOptions.ReducerOptions,
                options_kwargs={"keep_dims": False},
            )
        )
        return out_idx, out_shape

    def add_fully_connected(
        self,
        x_idx: int,
        x_shape: list[int],
        weight_oi: np.ndarray,
        bias_o: np.ndarray,
        name: str,
    ) -> tuple[int, list[int]]:
        w_idx = self.add_const_tensor(f"{name}_w", weight_oi.astype(np.float32))
        b_idx = self.add_const_tensor(f"{name}_b", bias_o.astype(np.float32))
        out_shape = [x_shape[0], weight_oi.shape[0]]
        out_idx = self.add_activation_tensor(name, out_shape)
        self._get_opcode_index(tflite.BuiltinOperator.FULLY_CONNECTED)
        self.ops.append(
            OpSpec(
                builtin_code=tflite.BuiltinOperator.FULLY_CONNECTED,
                inputs=[x_idx, w_idx, b_idx],
                outputs=[out_idx],
                options_type=tflite.BuiltinOptions.FullyConnectedOptions,
                options_kwargs={"fused_act": tflite.ActivationFunctionType.NONE},
            )
        )
        return out_idx, out_shape

    def add_logistic(self, x_idx: int, x_shape: list[int], name: str) -> tuple[int, list[int]]:
        out_idx = self.add_activation_tensor(name, x_shape)
        self._get_opcode_index(tflite.BuiltinOperator.LOGISTIC)
        self.ops.append(
            OpSpec(
                builtin_code=tflite.BuiltinOperator.LOGISTIC,
                inputs=[x_idx],
                outputs=[out_idx],
                options_type=tflite.BuiltinOptions.NONE,
                options_kwargs=None,
            )
        )
        return out_idx, x_shape

    def serialize(self, input_idx: int, output_idx: int, description: str) -> bytes:
        builder = flatbuffers.Builder(1024 * 1024)

        # 1. Buffers
        buf_offsets = []
        for raw in self.buffers:
            if len(raw) > 0:
                data_vec = builder.CreateByteVector(raw)
                tflite.BufferStart(builder)
                tflite.BufferAddData(builder, data_vec)
                buf_offsets.append(tflite.BufferEnd(builder))
            else:
                tflite.BufferStart(builder)
                buf_offsets.append(tflite.BufferEnd(builder))
        tflite.ModelStartBuffersVector(builder, len(buf_offsets))
        for off in reversed(buf_offsets):
            builder.PrependUOffsetTRelative(off)
        buffers_vec = builder.EndVector()

        # 2. OperatorCodes
        opcode_offsets = []
        for code in self.op_codes:
            tflite.OperatorCodeStart(builder)
            tflite.OperatorCodeAddDeprecatedBuiltinCode(builder, code if code < 127 else 127)
            tflite.OperatorCodeAddVersion(builder, 1)
            tflite.OperatorCodeAddBuiltinCode(builder, code)
            opcode_offsets.append(tflite.OperatorCodeEnd(builder))
        tflite.ModelStartOperatorCodesVector(builder, len(opcode_offsets))
        for off in reversed(opcode_offsets):
            builder.PrependUOffsetTRelative(off)
        opcodes_vec = builder.EndVector()

        # 3. Tensors
        tensor_offsets = []
        for t in self.tensors:
            name_off = builder.CreateString(t.name)
            tflite.TensorStartShapeVector(builder, len(t.shape))
            for dim in reversed(t.shape):
                builder.PrependInt32(dim)
            shape_vec = builder.EndVector()

            tflite.TensorStart(builder)
            tflite.TensorAddShape(builder, shape_vec)
            tflite.TensorAddType(builder, t.dtype)
            tflite.TensorAddBuffer(builder, t.buffer_idx)
            tflite.TensorAddName(builder, name_off)
            tensor_offsets.append(tflite.TensorEnd(builder))
        tflite.SubGraphStartTensorsVector(builder, len(tensor_offsets))
        for off in reversed(tensor_offsets):
            builder.PrependUOffsetTRelative(off)
        tensors_vec = builder.EndVector()

        # 4. Operators
        op_offsets = []
        for op in self.ops:
            tflite.OperatorStartInputsVector(builder, len(op.inputs))
            for idx in reversed(op.inputs):
                builder.PrependInt32(idx)
            in_vec = builder.EndVector()

            tflite.OperatorStartOutputsVector(builder, len(op.outputs))
            for idx in reversed(op.outputs):
                builder.PrependInt32(idx)
            out_vec = builder.EndVector()

            opt_off = 0
            kw = op.options_kwargs or {}
            if op.options_type == tflite.BuiltinOptions.Conv2DOptions:
                tflite.Conv2DOptionsStart(builder)
                tflite.Conv2DOptionsAddPadding(builder, kw["padding"])
                tflite.Conv2DOptionsAddStrideW(builder, kw["stride_w"])
                tflite.Conv2DOptionsAddStrideH(builder, kw["stride_h"])
                tflite.Conv2DOptionsAddFusedActivationFunction(builder, kw["fused_act"])
                opt_off = tflite.Conv2DOptionsEnd(builder)
            elif op.options_type == tflite.BuiltinOptions.DepthwiseConv2DOptions:
                tflite.DepthwiseConv2DOptionsStart(builder)
                tflite.DepthwiseConv2DOptionsAddPadding(builder, kw["padding"])
                tflite.DepthwiseConv2DOptionsAddStrideW(builder, kw["stride_w"])
                tflite.DepthwiseConv2DOptionsAddStrideH(builder, kw["stride_h"])
                tflite.DepthwiseConv2DOptionsAddDepthMultiplier(builder, kw["depth_multiplier"])
                tflite.DepthwiseConv2DOptionsAddFusedActivationFunction(builder, kw["fused_act"])
                opt_off = tflite.DepthwiseConv2DOptionsEnd(builder)
            elif op.options_type == tflite.BuiltinOptions.AddOptions:
                tflite.AddOptionsStart(builder)
                tflite.AddOptionsAddFusedActivationFunction(builder, kw["fused_act"])
                opt_off = tflite.AddOptionsEnd(builder)
            elif op.options_type == tflite.BuiltinOptions.MulOptions:
                tflite.MulOptionsStart(builder)
                tflite.MulOptionsAddFusedActivationFunction(builder, kw["fused_act"])
                opt_off = tflite.MulOptionsEnd(builder)
            elif op.options_type == tflite.BuiltinOptions.PadOptions:
                tflite.PadOptionsStart(builder)
                opt_off = tflite.PadOptionsEnd(builder)
            elif op.options_type == tflite.BuiltinOptions.ReducerOptions:
                tflite.ReducerOptionsStart(builder)
                tflite.ReducerOptionsAddKeepDims(builder, kw["keep_dims"])
                opt_off = tflite.ReducerOptionsEnd(builder)
            elif op.options_type == tflite.BuiltinOptions.FullyConnectedOptions:
                tflite.FullyConnectedOptionsStart(builder)
                tflite.FullyConnectedOptionsAddFusedActivationFunction(builder, kw["fused_act"])
                opt_off = tflite.FullyConnectedOptionsEnd(builder)

            tflite.OperatorStart(builder)
            tflite.OperatorAddOpcodeIndex(builder, self._get_opcode_index(op.builtin_code))
            tflite.OperatorAddInputs(builder, in_vec)
            tflite.OperatorAddOutputs(builder, out_vec)
            if op.options_type != tflite.BuiltinOptions.NONE:
                tflite.OperatorAddBuiltinOptionsType(builder, op.options_type)
                tflite.OperatorAddBuiltinOptions(builder, opt_off)
            op_offsets.append(tflite.OperatorEnd(builder))

        tflite.SubGraphStartOperatorsVector(builder, len(op_offsets))
        for off in reversed(op_offsets):
            builder.PrependUOffsetTRelative(off)
        ops_vec = builder.EndVector()

        # 5. SubGraph inputs/outputs
        tflite.SubGraphStartInputsVector(builder, 1)
        builder.PrependInt32(input_idx)
        sg_in = builder.EndVector()

        tflite.SubGraphStartOutputsVector(builder, 1)
        builder.PrependInt32(output_idx)
        sg_out = builder.EndVector()

        sg_name = builder.CreateString("main")
        tflite.SubGraphStart(builder)
        tflite.SubGraphAddTensors(builder, tensors_vec)
        tflite.SubGraphAddInputs(builder, sg_in)
        tflite.SubGraphAddOutputs(builder, sg_out)
        tflite.SubGraphAddOperators(builder, ops_vec)
        tflite.SubGraphAddName(builder, sg_name)
        sg_off = tflite.SubGraphEnd(builder)

        tflite.ModelStartSubgraphsVector(builder, 1)
        builder.PrependUOffsetTRelative(sg_off)
        sgs_vec = builder.EndVector()

        desc_off = builder.CreateString(description)
        tflite.ModelStart(builder)
        tflite.ModelAddVersion(builder, 3)
        tflite.ModelAddOperatorCodes(builder, opcodes_vec)
        tflite.ModelAddSubgraphs(builder, sgs_vec)
        tflite.ModelAddDescription(builder, desc_off)
        tflite.ModelAddBuffers(builder, buffers_vec)
        model_off = tflite.ModelEnd(builder)

        builder.Finish(model_off, b"TFL3")
        return bytes(builder.Output())


def export_mobilenet_v2_to_tflite(
    model: nn.Module,
    out_path: Path,
    img_size: int = 128,
) -> bytes:
    """Export a torchvision MobileNetV2 binary classifier to a TFLite FlatBuffer."""
    model.eval()
    gb = TFLiteGraphBuilder()

    cur_shape = [1, img_size, img_size, 3]
    input_idx = gb.add_activation_tensor("rgb_input", cur_shape)
    cur_idx = input_idx

    # Normalize raw [0..255] RGB input -> (x / 255 - mean) / std before stem PAD
    neg_mean_idx = gb.add_const_tensor("norm_neg_mean", (-IMAGENET_MEAN * 255.0).reshape(1, 1, 1, 3))
    inv_std_idx = gb.add_const_tensor("norm_inv_std", (1.0 / (IMAGENET_STD * 255.0)).reshape(1, 1, 1, 3))
    cur_idx, cur_shape = gb.add_add(cur_idx, neg_mean_idx, cur_shape, "norm_shift")
    cur_idx, cur_shape = gb.add_mul(cur_idx, inv_std_idx, cur_shape, "norm_scale")

    # Stem: features[0] is Conv2dNormActivation(Conv2d, BatchNorm2d, ReLU6)
    stem = model.features[0]
    w0, b0 = fold_conv_bn(stem[0], stem[1])
    cur_idx, cur_shape = gb.add_conv2d(
        cur_idx,
        cur_shape,
        w0,
        b0,
        stride=stem[0].stride[0],
        padding=stem[0].padding[0],
        fused_act=tflite.ActivationFunctionType.RELU6,
        name="stem",
    )

    # InvertedResidual blocks: features[1..17]
    for block_idx in range(1, 18):
        block = model.features[block_idx]
        residual_idx = cur_idx
        layers = list(block.conv)

        # Case A: expand_ratio == 1 -> [dw Conv2dNormActivation, pw Conv2d, pw BN]
        # Case B: expand_ratio > 1  -> [pw1 Conv2dNormActivation, dw Conv2dNormActivation, pw2 Conv2d, pw2 BN]
        step = 0
        for sub in layers:
            if isinstance(sub, nn.Sequential):
                conv = sub[0]
                bn = sub[1]
                w, b = fold_conv_bn(conv, bn)
                if conv.groups == conv.in_channels and conv.groups > 1:
                    cur_idx, cur_shape = gb.add_depthwise_conv2d(
                        cur_idx,
                        cur_shape,
                        w,
                        b,
                        stride=conv.stride[0],
                        padding=conv.padding[0],
                        fused_act=tflite.ActivationFunctionType.RELU6,
                        name=f"b{block_idx}_dw_{step}",
                    )
                else:
                    cur_idx, cur_shape = gb.add_conv2d(
                        cur_idx,
                        cur_shape,
                        w,
                        b,
                        stride=conv.stride[0],
                        padding=conv.padding[0],
                        fused_act=tflite.ActivationFunctionType.RELU6,
                        name=f"b{block_idx}_pw_{step}",
                    )
                step += 1

        # Final linear projection in InvertedResidual: Conv2d followed by BatchNorm2d
        proj_conv = layers[-2]
        proj_bn = layers[-1]
        assert isinstance(proj_conv, nn.Conv2d) and isinstance(proj_bn, nn.BatchNorm2d)
        wp, bp = fold_conv_bn(proj_conv, proj_bn)
        cur_idx, cur_shape = gb.add_conv2d(
            cur_idx,
            cur_shape,
            wp,
            bp,
            stride=proj_conv.stride[0],
            padding=proj_conv.padding[0],
            fused_act=tflite.ActivationFunctionType.NONE,
            name=f"b{block_idx}_proj",
        )

        if getattr(block, "use_res_connect", False):
            cur_idx, cur_shape = gb.add_add(cur_idx, residual_idx, cur_shape, f"b{block_idx}_add")

    # Last 1x1 conv: features[18]
    last_conv = model.features[18]
    wl, bl = fold_conv_bn(last_conv[0], last_conv[1])
    cur_idx, cur_shape = gb.add_conv2d(
        cur_idx,
        cur_shape,
        wl,
        bl,
        stride=last_conv[0].stride[0],
        padding=last_conv[0].padding[0],
        fused_act=tflite.ActivationFunctionType.RELU6,
        name="head_conv",
    )

    # Global Average Pooling -> [1, 1280]
    cur_idx, cur_shape = gb.add_global_avg_pool(cur_idx, cur_shape, "global_pool")

    # Linear(1280, 1) -> Sigmoid
    fc = model.classifier[1]
    assert isinstance(fc, nn.Linear)
    fc_w = fc.weight.detach().cpu().numpy().astype(np.float32)
    fc_b = fc.bias.detach().cpu().numpy().astype(np.float32)
    cur_idx, cur_shape = gb.add_fully_connected(cur_idx, cur_shape, fc_w, fc_b, "classifier_fc")
    out_idx, _ = gb.add_logistic(cur_idx, cur_shape, "spectacles_prob")

    tflite_bytes = gb.serialize(
        input_idx=input_idx,
        output_idx=out_idx,
        description="SpectaCare MobileNetV2 spectacle classifier",
    )
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_bytes(tflite_bytes)
    return tflite_bytes


def verify_tflite_flatbuffer(tflite_bytes: bytes, pt_model: nn.Module, sample_rgb_uint8: np.ndarray) -> float:
    """
    Parses the serialized .tflite FlatBuffer bytes and executes the graph ops
    independently to verify schema integrity and numerical equivalence with PyTorch.
    Returns max absolute probability difference across the batch.
    """
    assert tflite.Model.ModelBufferHasIdentifier(tflite_bytes, 0), "Missing TFL3 FlatBuffer identifier!"
    tfl_model = tflite.Model.GetRootAsModel(tflite_bytes, 0)
    assert tfl_model.Version() == 3
    assert tfl_model.SubgraphsLength() == 1
    sg = tfl_model.Subgraphs(0)

    def read_tensor_const(tensor_idx: int) -> np.ndarray:
        t = sg.Tensors(tensor_idx)
        buf = tfl_model.Buffers(t.Buffer()).DataAsNumpy()
        shape = [t.Shape(i) for i in range(t.ShapeLength())]
        dtype = np.float32 if t.Type() == tflite.TensorType.FLOAT32 else np.int32
        return np.frombuffer(buf.tobytes(), dtype=dtype).reshape(shape).copy()

    # Execute parsed TFLite graph using torch.nn.functional on NHWC->NCHW tensors to prove exact equivalence.
    values: dict[int, torch.Tensor] = {}
    in_idx = sg.Inputs(0)
    x_nhwc = torch.from_numpy(sample_rgb_uint8.astype(np.float32))
    values[in_idx] = x_nhwc

    for op_i in range(sg.OperatorsLength()):
        op = sg.Operators(op_i)
        code = tfl_model.OperatorCodes(op.OpcodeIndex()).BuiltinCode()
        ins = [op.Inputs(k) for k in range(op.InputsLength())]
        out_idx = op.Outputs(0)

        if code == tflite.BuiltinOperator.PAD:
            x = values[ins[0]].permute(0, 3, 1, 2)  # NCHW
            pads = read_tensor_const(ins[1])  # [4, 2]: N, H, W, C
            pad_tuple = (int(pads[2, 0]), int(pads[2, 1]), int(pads[1, 0]), int(pads[1, 1]))
            values[out_idx] = F.pad(x, pad_tuple).permute(0, 2, 3, 1)

        elif code == tflite.BuiltinOperator.CONV_2D:
            opt = tflite.Conv2DOptions()
            opt.Init(op.BuiltinOptions().Bytes, op.BuiltinOptions().Pos)
            x = values[ins[0]].permute(0, 3, 1, 2)
            w = torch.from_numpy(np.transpose(read_tensor_const(ins[1]), (0, 3, 1, 2)))
            b = torch.from_numpy(read_tensor_const(ins[2]))
            pad = 1 if opt.Padding() == tflite.Padding.SAME and w.shape[-1] == 3 else 0
            y = F.conv2d(x, w, b, stride=(opt.StrideH(), opt.StrideW()), padding=pad)
            if opt.FusedActivationFunction() == tflite.ActivationFunctionType.RELU6:
                y = F.relu6(y)
            values[out_idx] = y.permute(0, 2, 3, 1)

        elif code == tflite.BuiltinOperator.DEPTHWISE_CONV_2D:
            opt = tflite.DepthwiseConv2DOptions()
            opt.Init(op.BuiltinOptions().Bytes, op.BuiltinOptions().Pos)
            x = values[ins[0]].permute(0, 3, 1, 2)
            w_1hwc = read_tensor_const(ins[1])
            w = torch.from_numpy(np.transpose(w_1hwc, (3, 0, 1, 2)))
            b = torch.from_numpy(read_tensor_const(ins[2]))
            pad = 1 if opt.Padding() == tflite.Padding.SAME and w.shape[-1] == 3 else 0
            y = F.conv2d(x, w, b, stride=(opt.StrideH(), opt.StrideW()), padding=pad, groups=w.shape[0])
            if opt.FusedActivationFunction() == tflite.ActivationFunctionType.RELU6:
                y = F.relu6(y)
            values[out_idx] = y.permute(0, 2, 3, 1)

        elif code == tflite.BuiltinOperator.ADD:
            rhs = values[ins[1]] if ins[1] in values else torch.from_numpy(read_tensor_const(ins[1]))
            values[out_idx] = values[ins[0]] + rhs

        elif code == tflite.BuiltinOperator.MUL:
            rhs = values[ins[1]] if ins[1] in values else torch.from_numpy(read_tensor_const(ins[1]))
            values[out_idx] = values[ins[0]] * rhs

        elif code == tflite.BuiltinOperator.MEAN:
            values[out_idx] = values[ins[0]].mean(dim=(1, 2))

        elif code == tflite.BuiltinOperator.FULLY_CONNECTED:
            w = torch.from_numpy(read_tensor_const(ins[1]))
            b = torch.from_numpy(read_tensor_const(ins[2]))
            values[out_idx] = F.linear(values[ins[0]], w, b)

        elif code == tflite.BuiltinOperator.LOGISTIC:
            values[out_idx] = torch.sigmoid(values[ins[0]])

        else:
            raise ValueError(f"Unexpected operator code: {code}")

    tfl_probs = values[sg.Outputs(0)].detach().numpy().ravel()

    # Compare against PyTorch model with ImageNet normalization
    pt_model.eval()
    with torch.no_grad():
        x_pt = torch.from_numpy(sample_rgb_uint8.astype(np.float32) / 255.0).permute(0, 3, 1, 2)
        mean = torch.tensor(IMAGENET_MEAN).view(1, 3, 1, 1)
        std = torch.tensor(IMAGENET_STD).view(1, 3, 1, 1)
        x_pt = (x_pt - mean) / std
        pt_probs = torch.sigmoid(pt_model(x_pt)).numpy().ravel()

    return float(np.max(np.abs(tfl_probs - pt_probs)))

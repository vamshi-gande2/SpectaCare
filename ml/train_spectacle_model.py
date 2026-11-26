"""
SpectaCare Phase 3 - MobileNetV2 Training & TFLite Export Script

Trains a pretrained MobileNetV2 binary classifier (no_spectacles vs spectacles)
using PyTorch + torchvision on the prepared eye-region dataset, evaluates on the
held-out test split, exports a TFLite v3 FlatBuffer (.tflite) to
android/app/src/main/assets/, and verifies numerical equivalence against PyTorch.
"""

from __future__ import annotations

import copy
import json
from pathlib import Path

import numpy as np
import torch
import torch.nn as nn
from PIL import Image
from sklearn.metrics import classification_report, confusion_matrix
from torch.utils.data import DataLoader
from torchvision import datasets, models, transforms

from tflite_exporter import (
    IMAGENET_MEAN,
    IMAGENET_STD,
    export_mobilenet_v2_to_tflite,
    verify_tflite_flatbuffer,
)

SEED = 42
IMG_SIZE = 128
BATCH_SIZE = 32
EPOCHS_HEAD = 5
EPOCHS_FINETUNE = 8

ML_DIR = Path(__file__).resolve().parent
PREPARED_DIR = ML_DIR / "datasets" / "prepared"
ARTIFACTS_DIR = ML_DIR / "artifacts"
ANDROID_ASSETS_DIR = ML_DIR.parent / "android" / "app" / "src" / "main" / "assets"


def set_seed(seed: int) -> None:
    np.random.seed(seed)
    torch.manual_seed(seed)


def evaluate(model: nn.Module, loader: DataLoader, device: torch.device) -> tuple[float, list[int], list[int]]:
    model.eval()
    y_true: list[int] = []
    y_pred: list[int] = []
    with torch.no_grad():
        for images, labels in loader:
            images = images.to(device)
            logits = model(images).squeeze(1)
            probs = torch.sigmoid(logits).cpu().numpy()
            preds = (probs >= 0.5).astype(int)
            y_true.extend(labels.numpy().astype(int).tolist())
            y_pred.extend(preds.tolist())
    acc = float(np.mean(np.array(y_true) == np.array(y_pred)))
    return acc, y_true, y_pred


def main() -> None:
    set_seed(SEED)
    ARTIFACTS_DIR.mkdir(parents=True, exist_ok=True)
    ANDROID_ASSETS_DIR.mkdir(parents=True, exist_ok=True)

    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    print(f"Training on device: {device}")

    train_tf = transforms.Compose([
        transforms.Resize((IMG_SIZE, IMG_SIZE)),
        transforms.RandomHorizontalFlip(p=0.5),
        transforms.RandomRotation(degrees=8),
        transforms.ColorJitter(brightness=0.18, contrast=0.18, saturation=0.10),
        transforms.ToTensor(),
        transforms.Normalize(mean=IMAGENET_MEAN.tolist(), std=IMAGENET_STD.tolist()),
    ])
    eval_tf = transforms.Compose([
        transforms.Resize((IMG_SIZE, IMG_SIZE)),
        transforms.ToTensor(),
        transforms.Normalize(mean=IMAGENET_MEAN.tolist(), std=IMAGENET_STD.tolist()),
    ])

    train_ds = datasets.ImageFolder(PREPARED_DIR / "train", transform=train_tf)
    val_ds = datasets.ImageFolder(PREPARED_DIR / "val", transform=eval_tf)
    test_ds = datasets.ImageFolder(PREPARED_DIR / "test", transform=eval_tf)

    print(f"Class mapping: {train_ds.class_to_idx}")
    if train_ds.class_to_idx != {"no_spectacles": 0, "spectacles": 1}:
        raise RuntimeError(f"Unexpected class mapping: {train_ds.class_to_idx}")

    targets = np.array(train_ds.targets)
    pos_count = float(np.sum(targets == 1))
    neg_count = float(np.sum(targets == 0))
    pos_weight = torch.tensor([neg_count / max(pos_count, 1.0)], dtype=torch.float32, device=device)
    print(f"Train samples: neg={int(neg_count)}, pos={int(pos_count)}, pos_weight={pos_weight.item():.3f}")

    train_loader = DataLoader(train_ds, batch_size=BATCH_SIZE, shuffle=True, num_workers=0)
    val_loader = DataLoader(val_ds, batch_size=BATCH_SIZE, shuffle=False, num_workers=0)
    test_loader = DataLoader(test_ds, batch_size=BATCH_SIZE, shuffle=False, num_workers=0)

    model = models.mobilenet_v2(weights=models.MobileNet_V2_Weights.DEFAULT)
    model.classifier = nn.Sequential(
        nn.Dropout(p=0.25),
        nn.Linear(model.last_channel, 1),
    )
    model = model.to(device)

    criterion = nn.BCEWithLogitsLoss(pos_weight=pos_weight)

    # Stage 1: Train classifier head while backbone is frozen.
    for param in model.features.parameters():
        param.requires_grad = False

    optimizer = torch.optim.AdamW(model.classifier.parameters(), lr=1e-3, weight_decay=1e-4)
    best_val_acc = -1.0
    best_state = copy.deepcopy(model.state_dict())

    print("\n--- Stage 1: Head training ---")
    for epoch in range(1, EPOCHS_HEAD + 1):
        model.train()
        running_loss = 0.0
        for images, labels in train_loader:
            images = images.to(device)
            labels_f = labels.float().to(device)
            optimizer.zero_grad()
            logits = model(images).squeeze(1)
            loss = criterion(logits, labels_f)
            loss.backward()
            optimizer.step()
            running_loss += float(loss.item()) * len(labels)

        val_acc, _, _ = evaluate(model, val_loader, device)
        avg_loss = running_loss / len(train_ds)
        print(f"Epoch {epoch}/{EPOCHS_HEAD} - train_loss={avg_loss:.4f} val_acc={val_acc:.4f}")
        if val_acc > best_val_acc:
            best_val_acc = val_acc
            best_state = copy.deepcopy(model.state_dict())

    # Stage 2: Fine-tune top MobileNetV2 blocks.
    print("\n--- Stage 2: Fine-tuning top MobileNetV2 blocks ---")
    for block in list(model.features.children())[-6:]:
        for param in block.parameters():
            param.requires_grad = True

    optimizer = torch.optim.AdamW(
        filter(lambda p: p.requires_grad, model.parameters()),
        lr=2e-4,
        weight_decay=1e-4,
    )
    scheduler = torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, T_max=EPOCHS_FINETUNE)

    for epoch in range(1, EPOCHS_FINETUNE + 1):
        model.train()
        running_loss = 0.0
        for images, labels in train_loader:
            images = images.to(device)
            labels_f = labels.float().to(device)
            optimizer.zero_grad()
            logits = model(images).squeeze(1)
            loss = criterion(logits, labels_f)
            loss.backward()
            optimizer.step()
            running_loss += float(loss.item()) * len(labels)
        scheduler.step()

        val_acc, _, _ = evaluate(model, val_loader, device)
        avg_loss = running_loss / len(train_ds)
        print(f"Fine-tune {epoch}/{EPOCHS_FINETUNE} - train_loss={avg_loss:.4f} val_acc={val_acc:.4f}")
        if val_acc >= best_val_acc:
            best_val_acc = val_acc
            best_state = copy.deepcopy(model.state_dict())

    model.load_state_dict(best_state)
    model_cpu = model.to("cpu").eval()

    test_acc, y_true, y_pred = evaluate(model_cpu, test_loader, torch.device("cpu"))
    cm = confusion_matrix(y_true, y_pred).tolist()
    report = classification_report(
        y_true,
        y_pred,
        target_names=["no_spectacles", "spectacles"],
        output_dict=True,
    )
    print(f"\nHeld-out test accuracy: {test_acc:.4f} (n={len(y_true)})")
    print("Confusion matrix:", cm)

    # Save PyTorch weights and export TFLite FlatBuffer.
    torch.save(model_cpu.state_dict(), ARTIFACTS_DIR / "spectacle_mobilenetv2.pt")
    tflite_artifact = ARTIFACTS_DIR / "spectacle_classifier.tflite"
    tflite_android = ANDROID_ASSETS_DIR / "spectacle_classifier.tflite"

    tflite_bytes = export_mobilenet_v2_to_tflite(model_cpu, tflite_artifact, img_size=IMG_SIZE)
    tflite_android.write_bytes(tflite_bytes)

    labels_text = "no_spectacles\nspectacles\n"
    (ARTIFACTS_DIR / "labels.txt").write_text(labels_text, encoding="utf-8")
    (ANDROID_ASSETS_DIR / "labels.txt").write_text(labels_text, encoding="utf-8")

    # Verify TFLite FlatBuffer numerically on real held-out test images.
    sample_imgs = []
    for path, _ in test_ds.samples[:12]:
        with Image.open(path) as im:
            sample_imgs.append(np.array(im.convert("RGB").resize((IMG_SIZE, IMG_SIZE)), dtype=np.uint8))
    max_diff = verify_tflite_flatbuffer(tflite_bytes, model_cpu, np.stack(sample_imgs, axis=0))

    metrics_payload = {
        "model": "MobileNetV2 (ImageNet pretrained, fine-tuned, TFLite v3 float32)",
        "input_shape": [1, IMG_SIZE, IMG_SIZE, 3],
        "best_val_accuracy": round(best_val_acc, 4),
        "test_accuracy": round(test_acc, 4),
        "test_samples": len(y_true),
        "confusion_matrix": cm,
        "classification_report": report,
        "tflite_size_kb": round(len(tflite_bytes) / 1024.0, 2),
        "tflite_vs_pytorch_max_abs_diff": max_diff,
    }
    (ARTIFACTS_DIR / "training_metrics.json").write_text(
        json.dumps(metrics_payload, indent=2),
        encoding="utf-8",
    )
    print(
        f"Exported {tflite_android} ({metrics_payload['tflite_size_kb']} KB) | "
        f"TFLite vs PyTorch max abs diff: {max_diff:.2e}"
    )


if __name__ == "__main__":
    main()

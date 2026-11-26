"""
SpectaCare Phase 3 - Dataset Preparation Script

Downloads free, public face datasets with spectacle / no-spectacle labels from Hugging Face:
1. youngp5/detecting_glasses (249 face images)
2. giqu/glasses_celeb (1,650 face images)

Crops the upper-face / eye-bridge region matching SpectaCare's Android FaceCropCalculator
and organizes balanced train / val / test splits under ml/datasets/prepared/.
"""

from __future__ import annotations

import random
import shutil
from pathlib import Path

from huggingface_hub import snapshot_download
from PIL import Image, ImageOps
from sklearn.model_selection import train_test_split

SEED = 42
TARGET_SIZE = (128, 128)
IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png", ".webp", ".bmp"}

ML_DIR = Path(__file__).resolve().parent
RAW_DIR = ML_DIR / "datasets" / "raw"
PREPARED_DIR = ML_DIR / "datasets" / "prepared"


def crop_eye_bridge_region(pil_img: Image.Image) -> Image.Image:
    """
    Extracts the upper-face eye and nose-bridge band matching the Android
    FaceCropCalculator crop window before resizing to 128x128 RGB.
    """
    w, h = pil_img.size
    left = max(0, int(w * 0.12))
    right = min(w, int(w * 0.88))
    top = max(0, int(h * 0.20))
    bottom = min(h, int(h * 0.62))

    cropped = pil_img.crop((left, top, right, bottom))
    return cropped.resize(TARGET_SIZE, Image.Resampling.BILINEAR)


def collect_labeled_images() -> list[tuple[Path, str, str | None]]:
    """Download public datasets (if not cached) and collect (image_path, class_name, fixed_split)."""
    RAW_DIR.mkdir(parents=True, exist_ok=True)

    detect_dir = Path(
        snapshot_download(
            repo_id="youngp5/detecting_glasses",
            repo_type="dataset",
            local_dir=str(RAW_DIR / "detecting_glasses"),
        )
    )
    celeb_dir = Path(
        snapshot_download(
            repo_id="giqu/glasses_celeb",
            repo_type="dataset",
            local_dir=str(RAW_DIR / "glasses_celeb"),
        )
    )

    records: list[tuple[Path, str, str | None]] = []

    for path in detect_dir.rglob("*"):
        if not path.is_file() or path.suffix.lower() not in IMAGE_EXTENSIONS:
            continue
        parent_name = path.parent.name.lower()
        grandparent_name = path.parent.parent.name.lower()
        if parent_name == "no glasses":
            label = "no_spectacles"
        elif parent_name == "glasses":
            label = "spectacles"
        else:
            continue

        fixed_split = None
        if grandparent_name == "test":
            fixed_split = "test"
        elif grandparent_name == "valid":
            fixed_split = "val"
        records.append((path, label, fixed_split))

    for path in celeb_dir.rglob("*"):
        if not path.is_file() or path.suffix.lower() not in IMAGE_EXTENSIONS:
            continue
        rel_parts = [p.lower() for p in path.relative_to(celeb_dir).parts]
        if not rel_parts:
            continue
        top_folder = rel_parts[0]
        if top_folder == "without glasses":
            label = "no_spectacles"
        elif top_folder == "glasses":
            label = "spectacles"
        else:
            continue
        records.append((path, label, None))

    return records


def save_prepared_image(src_path: Path, dst_path: Path) -> bool:
    try:
        with Image.open(src_path) as img:
            fixed = ImageOps.exif_transpose(img).convert("RGB")
            eye_crop = crop_eye_bridge_region(fixed)
            dst_path.parent.mkdir(parents=True, exist_ok=True)
            eye_crop.save(dst_path, format="JPEG", quality=92)
        return True
    except Exception:
        return False


def main() -> None:
    random.seed(SEED)
    if PREPARED_DIR.exists():
        shutil.rmtree(PREPARED_DIR)

    records = collect_labeled_images()
    print(f"Collected {len(records)} raw labeled images.")

    fixed_records = [r for r in records if r[2] is not None]
    pool_records = [(p, lbl) for p, lbl, sp in records if sp is None]

    pool_paths = [p for p, _ in pool_records]
    pool_labels = [lbl for _, lbl in pool_records]

    train_p, temp_p, train_l, temp_l = train_test_split(
        pool_paths,
        pool_labels,
        test_size=0.25,
        random_state=SEED,
        stratify=pool_labels,
    )
    val_p, test_p, val_l, test_l = train_test_split(
        temp_p,
        temp_l,
        test_size=0.40,
        random_state=SEED,
        stratify=temp_l,
    )

    assignments: list[tuple[Path, str, str]] = []
    assignments.extend((p, lbl, split) for p, lbl, split in fixed_records)
    assignments.extend((p, lbl, "train") for p, lbl in zip(train_p, train_l))
    assignments.extend((p, lbl, "val") for p, lbl in zip(val_p, val_l))
    assignments.extend((p, lbl, "test") for p, lbl in zip(test_p, test_l))

    counts: dict[str, dict[str, int]] = {
        "train": {"no_spectacles": 0, "spectacles": 0},
        "val": {"no_spectacles": 0, "spectacles": 0},
        "test": {"no_spectacles": 0, "spectacles": 0},
    }

    for idx, (src_path, label, split) in enumerate(assignments):
        dst_path = PREPARED_DIR / split / label / f"img_{idx:05d}.jpg"
        if save_prepared_image(src_path, dst_path):
            counts[split][label] += 1

    print("Prepared dataset counts:")
    for split, cls_counts in counts.items():
        total = sum(cls_counts.values())
        print(f"  {split}: {cls_counts} (total={total})")


if __name__ == "__main__":
    main()

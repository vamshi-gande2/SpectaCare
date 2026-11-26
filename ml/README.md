# SpectaCare AI Training Pipeline (100% Free Tools)

This folder contains the reproducible Python pipeline used to prepare the spectacle classification dataset, train a **MobileNetV2** classifier using PyTorch + `torchvision`, and export a standard **TensorFlow Lite (`TFL3`) `.tflite` FlatBuffer** model for on-device Android inference.

## 1. Free Datasets Used
- **Public Face Datasets on Hugging Face**:
  - `youngp5/detecting_glasses` (249 labeled `glasses` / `no glasses` face images with train/valid/test splits)
  - `giqu/glasses_celeb` (1,650 labeled celebrity faces `glasses` / `without glasses`)
- **Optional Custom Personal Data**:
  To improve accuracy on your own frames (e.g., thin wire rims, rimless glasses, indoor/night lighting), capture short front-camera photos of yourself **with** and **without** spectacles, place them under `ml/datasets/prepared/train/{spectacles,no_spectacles}/`, and re-run `train_spectacle_model.py`.

## 2. How It Works
1. `prepare_dataset.py` downloads the free Hugging Face datasets and crops the upper-face eye and nose-bridge band matching `FaceCropCalculator` on Android, resizing each crop to `128x128` RGB.
2. `train_spectacle_model.py` fine-tunes an ImageNet-pretrained **MobileNetV2** classifier in two stages (frozen head + top block fine-tuning) with class-balanced BCE loss and data augmentation.
3. `tflite_exporter.py` folds ImageNet input normalization and every `BatchNorm2d` layer directly into `Conv2d` weights/biases and serializes the graph as a standard TFLite v3 FlatBuffer (`spectacle_classifier.tflite` + `labels.txt`) into `android/app/src/main/assets/`, verifying numerical equivalence against PyTorch.

## 3. Running Locally
```bash
cd ml
pip install -r requirements.txt
python prepare_dataset.py
python train_spectacle_model.py
```

## 4. Running on Google Colab (Free GPU Alternative)
You can run the exact same commands in a free Google Colab T4 notebook (`!pip install -r requirements.txt && python prepare_dataset.py && python train_spectacle_model.py`) and copy `spectacle_classifier.tflite` and `labels.txt` into `android/app/src/main/assets/`.

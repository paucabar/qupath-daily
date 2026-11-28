# Training CellPose-SAM from the command line

Step-by-step guide to fine-tuning a custom CellPose-SAM model using only the
terminal — no Jupyter notebook required. If you'd rather work in a notebook
(e.g. to see the loss plot inline as it happens), use `train_cpsam.ipynb`
instead; both use the same underlying scripts.

## Prerequisites

- A conda environment with Cellpose 4 (Cellpose-SAM), here called `cellpose-sam`, activated:
  ```
  conda create -n cellpose-sam python=3.10
  conda activate cellpose-sam
  pip install "cellpose>=4" matplotlib
  ```
  Tested with Python 3.10 and cellpose 4.0.8. `matplotlib` is optional (loss plot). For GPU training, install the CUDA build of PyTorch first,
  following the instructions at https://pytorch.org; otherwise PyTorch runs on the CPU. For the
  notebook, also install `jupyter` (or register the environment as a kernel in an existing Jupyter).
- All commands below are run from inside this folder (`training_template/`,
  or your own copy of it).

## Step 1 — Get your annotated data in

Export annotated image/mask pairs from QuPath using one of the scripts in
`export_annotations/cellpose_training/`. Each exported image produces a pair
of files named `<name>_img.tif` and `<name>_mask.tif`.

Place the pairs in the `data/` folder next to this README, either flat or
split into one subfolder per dataset:

```
data/
├── frame001_img.tif        ← flat: all images directly in data/
└── frame001_mask.tif
```

```
data/
├── experiment_A/           ← multi-dataset: one subfolder per dataset
│   ├── frame001_img.tif
│   └── frame001_mask.tif
└── experiment_B/
    ├── frame001_img.tif
    └── frame001_mask.tif
```

Don't mix the two layouts (loose files and subfolders) in the same `data/`
folder — `split_data.py` will refuse to run if it finds both.

## Step 2 — Split into train/test sets

```
python split_data.py data/
```

This creates `data/splits/train/` and `data/splits/test/` (90 / 10 % by
default). Files are hard-linked where possible, so this doesn't duplicate
disk space.

Examples for other cases:

```
# Reserve more data for testing
python split_data.py data/ --test_fraction 0.2

# Also hold out a separate eval set (untouched until final model checkpoint)
python split_data.py data/ --test_fraction 0.15 --eval_fraction 0.05

# Re-run the split after adding more annotated data
python split_data.py data/ --overwrite

# Reproduce the exact same split later (e.g. to compare two training runs)
python split_data.py data/ --seed 42
```

### Keeping related images together (time-lapse, several fields per well)

By default each image is assigned to a split on its own. If you exported
several frames of the same time-lapse, consecutive frames are nearly
identical: splitting them independently puts the same cells in both the
training and the test set, and the test score overestimates how well the
model works on new data. Group the images so that every group ends up whole
in one split:

```
# One group per exported image/stack: removes the _slice<z>_frame<t> (or
# _frame<t>) and _roi<i> suffixes added by the export scripts, so all frames, z-slices or
# regions exported from the same image form one group (slide03_roi1, slide03_roi2, ... -> slide03)
python split_data.py data/ --group_by stack

# Choose the test groups yourself (recommended: decide before annotating)
python split_data.py data/ --group_by stack --test_groups slide03,slide07

# One group per subfolder (multi-dataset layout), e.g. one folder per plate,
# slide or experiment
python split_data.py data/ --group_by folder

# Any other grouping with a regular expression: the first capture group is the
# group name. By well, for names such as plate1_B03_field2:
python split_data.py data/ --group_pattern "_([A-H]\d{2})_"

# By the first part of the name, e.g. animal or slide (mouse12 in mouse12_section3):
python split_data.py data/ --group_pattern "^([^_]+)_"
```

The script prints the groups it found; check them before training. A pattern
that matches nothing in a file name stops the script with an error naming that
file.

With grouping, `--test_fraction` and `--eval_fraction` are approximate,
because whole groups are drawn until the requested fraction is reached. The
script prints the images and groups in each split; with only a few large
groups, check that the test set is not much larger or smaller than intended.

## Step 3 — Train

```
python train_cpsam.py --model_name my_model
```

The trained model is saved to `models/my_model`. Default settings
(200 epochs, learning rate `1e-5`) are aimed at **fine-tuning with a small
dataset** — since CellPose-SAM already has strong pretrained features, a
small custom dataset usually needs adaptation rather than training from
scratch, and fewer epochs reduces the risk of overfitting to a handful of
images.

Typical cases:

```
# Small dataset, default fine-tuning settings
python train_cpsam.py --model_name my_model

# No GPU available on this machine
python train_cpsam.py --model_name my_model --no_gpu

# Larger dataset — train for longer
python train_cpsam.py --model_name my_model --n_epochs 600

# Using a custom split location (e.g. --eval_fraction was used in Step 2)
python train_cpsam.py --model_name my_model \
    --train_dir data/splits/train --test_dir data/splits/test
```

Run `python train_cpsam.py --help` for the full list of options
(`--learning_rate`, `--weight_decay`, `--save_every`, ...).

## Step 4 — Check the outputs

Everything is saved under `models/`:

- `<model_name>` — the trained model weights, ready to load with
  `models.CellposeModel(pretrained_model="models/<model_name>")`
- `<model_name>_losses.csv` — train/test loss per epoch
- `<model_name>_loss.png` — loss curve (only if `matplotlib` is installed —
  see note below)

Look at the loss curve before trusting the model: if train loss keeps
dropping while test loss flattens or rises, the model is overfitting —
consider fewer epochs, more training data, or a lower `--learning_rate`.

cellpose only evaluates the test set every few epochs (every 10th at the time
of writing) and reports `0.0` for the epochs in between. Those zeros are not
readings: they are left blank in the CSV and dropped from the plot, which marks
the real readings with dots. Note the CSV numbers epochs from 1 while cellpose's
own log numbers them from 0, so CSV epoch 51 is log epoch 50.

Treat the loss curve as a training-health check, not a quality score. The loss
is a pixel-wise regression on the flow field, while what you care about is
whether whole objects are found and outlined — the two can diverge, and a
checkpoint with slightly worse test loss can segment better. Step 5 measures
the thing you actually want.

## Step 5 — Compare models on the test set

Losses from different runs aren't comparable when the test sets differ, so to
score models against each other:

```
python evaluate_models.py --models cpsam models/my_model models/older_model
```

This runs each model over every pair in `data/splits/test/`, compares predicted
labels with the exported masks, and reports average precision (AP) at IoU
thresholds 0.50–0.95. AP here is cellpose's definition, `TP / (TP + FP + FN)` at
a given threshold — AP@0.5 says whether objects are found at all, the higher
thresholds say how well the outlines agree. The literal model name `cpsam`
scores the stock pretrained model, which is the baseline any fine-tune has to
beat.

With one subfolder per dataset in `data/`, results are also broken down by
dataset, which shows which dataset a model is weakest on — i.e. where annotating
more would pay. Results go to `evaluation/per_image_ap.csv` and
`evaluation/summary.csv`.

The test set is also the set whose loss you watched during training (Step 4), so
choosing the number of epochs or a checkpoint from it makes its scores slightly
optimistic. If you created an eval set in Step 2, score the final model on it once,
at the end, and report that number:

```
python evaluate_models.py --models cpsam models/my_model --test_dir data/splits/eval
```

```
# Also write the predicted labels as TIFFs, to look at the disagreements
python evaluate_models.py --models cpsam models/my_model --save_masks

# Re-score those saved predictions (different thresholds, say) without a GPU
python evaluate_models.py --models cpsam models/my_model --reuse_masks --no_gpu
```

Two things to keep in mind when reading the numbers. With the default split
(`--group_by file`), if several files are frames or crops of one image, that image
can contribute to both sides and the scores are optimistic as an estimate of
generalisation to new images; group the split (Step 2) to avoid this.
And if the masks were made by curating some model's predictions, that model is
partly being scored against its own output.

## Troubleshooting

- **`matplotlib` not installed** — training still completes and the CSV is
  still saved; only the PNG/PDF loss plot is skipped. Install with
  `pip install matplotlib` (don't use `conda install` — it tends to trigger
  a full environment solve/reshuffle in this environment).
- **`No image/mask pairs found`** from `evaluate_models.py` — it looks in
  `data/splits/test/`, so run `split_data.py` first. On Windows the script uses
  extended-length paths, which are only valid when absolute; a relative path is
  absolutised for you, but keep that in mind if the helpers get copied
  elsewhere.
- **`ERROR: no valid _img.tif/_mask.tif pairs found`** — check that both
  files of each pair share the same `<name>` prefix and are directly inside
  `data/` (or inside one of its dataset subfolders, not nested further).

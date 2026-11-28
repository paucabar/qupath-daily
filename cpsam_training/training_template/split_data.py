r"""
Split annotated image/mask pairs into train, test, and (optionally) eval sets.

Usage:
    python split_data.py data/
    python split_data.py data/ --test_fraction 0.15 --eval_fraction 0.05 --seed 42
    python split_data.py data/ --group_by stack
    python split_data.py data/ --group_by stack --test_groups slide03,slide07
    python split_data.py data/ --group_by folder
    python split_data.py data/ --group_pattern "_([A-H]\d{2})_"

Expects pairs of files named <stem>_img.tif and <stem>_mask.tif. Supports two layouts:
  - Flat:  data_dir contains _img.tif files directly
  - Multi: data_dir contains subdirectories, each holding _img.tif files (one per dataset)

Grouping. By default every image is assigned to a split on its own. Frames exported from the
same time-lapse stack are nearly identical, so splitting them independently puts the same cells
in train and test and overestimates performance. Use --group_by (or --group_pattern) to keep
related images together: all images of a group always end up in the same split.
  - file    (default) each image is its own group
  - stack   images exported from the same image: the _slice<z>_frame<t> (or _frame<t>) and
            _roi<i> suffixes added by the qupath-daily export scripts are removed from the name
  - folder  each subdirectory (multi-dataset layout) is one group
  --group_pattern REGEX  the group is the part of the image name matched by the first capture
            group of REGEX (or the whole match if it has none). Examples:
              "_([A-H]\d{2})_"  by well, for names such as plate1_B03_field2
              "^([^_]+)_"       by the first part of the name, e.g. mouse12 in mouse12_section3
With groups, --test_fraction and --eval_fraction are approximate: whole groups are drawn at
random until the requested fraction of images is reached. --test_groups names the test groups
explicitly instead (recommended: choose them before annotating the training set).

Splits are created in data_dir/splits/train/, /test/, and (if requested) /eval/.
Files are hard-linked where possible to avoid duplicating disk space; copied as fallback.
"""

import argparse
import os
import random
import re
import shutil
import sys
from pathlib import Path


def find_pairs(directory: Path) -> list[tuple[Path, Path]]:
    """Return validated (img, mask) pairs from a single flat directory."""
    pairs = []
    for img_path in sorted(directory.glob("*_img.tif"), key=lambda p: p.name):  # same order on every OS
        stem = img_path.name[: -len("_img.tif")]
        mask_path = directory / f"{stem}_mask.tif"
        if not mask_path.exists():
            print(f"  WARNING: no matching mask for {img_path.name} — skipped")
            continue
        pairs.append((img_path, mask_path))
    return pairs


def detect_layout(data_dir: Path) -> list[tuple[Path, Path]]:
    """
    Auto-detect flat vs. multi-dataset layout and return all valid (img, mask) pairs.

    Raises SystemExit with a descriptive message on ambiguous or empty input.
    """
    subdirs = [d for d in data_dir.iterdir() if d.is_dir() and d.name != "splits"]
    top_imgs = list(data_dir.glob("*_img.tif"))

    if top_imgs and subdirs:
        sys.exit(
            f"ERROR: '{data_dir}' contains both image files and subdirectories.\n"
            "Organise data as either:\n"
            "  - All images directly in the directory (flat), or\n"
            "  - All images inside subdirectories, one per dataset\n"
            "not a mix of both."
        )

    if top_imgs:
        print("Layout: flat (single dataset)")
        pairs = find_pairs(data_dir)
        if not pairs:
            sys.exit(f"ERROR: no valid _img.tif/_mask.tif pairs found in '{data_dir}'")
        return pairs

    if subdirs:
        print("Layout: multi-dataset (subdirectories)")
        all_pairs: list[tuple[Path, Path]] = []
        stems_seen: dict[str, str] = {}
        collisions: list[str] = []

        for subdir in sorted(subdirs, key=lambda p: p.name):
            pairs = find_pairs(subdir)
            if not pairs:
                print(f"  WARNING: '{subdir.name}' has no valid pairs — skipped")
                continue
            for img, mask in pairs:
                stem = img.name
                if stem in stems_seen:
                    collisions.append(
                        f"  '{stem}'  found in '{subdir.name}' and '{stems_seen[stem]}'"
                    )
                else:
                    stems_seen[stem] = subdir.name
                    all_pairs.append((img, mask))

        if collisions:
            sys.exit(
                "ERROR: duplicate filenames detected across datasets:\n"
                + "\n".join(collisions)
                + "\nRename the conflicting files before splitting."
            )
        if not all_pairs:
            sys.exit(
                f"ERROR: no valid image/mask pairs found in any subdirectory of '{data_dir}'"
            )
        return all_pairs

    sys.exit(f"ERROR: no _img.tif files or subdirectories found in '{data_dir}'")


def link_or_copy(src: Path, dst: Path) -> None:
    try:
        os.link(src, dst)
    except OSError:
        shutil.copy2(src, dst)


# Suffixes added by the qupath-daily export scripts (export_annotations/cellpose_training/)
STACK_SUFFIX = re.compile(r"((_slice\d+)?_frame\d+)?(_roi\d+)?$")


def stem_of(img: Path) -> str:
    return img.name[: -len("_img.tif")]


def group_key(img: Path, group_by: str, pattern: "re.Pattern | None") -> str:
    """Return the group an image belongs to; images of one group always share a split."""
    stem = stem_of(img)
    if pattern is not None:
        m = pattern.search(stem)
        if m is None:
            sys.exit(f"ERROR: --group_pattern does not match image name '{stem}'")
        return m.group(1) if pattern.groups else m.group(0)
    if group_by == "stack":
        return STACK_SUFFIX.sub("", stem)
    if group_by == "folder":
        return img.parent.name
    return stem


def draw_groups(groups: list[str], sizes: dict[str, int], n_target: int, keep: int) -> list[str]:
    """Take groups from the front of the (shuffled) list until n_target images are reached,
    always leaving at least `keep` groups for the other splits."""
    chosen, n = [], 0
    for g in groups:
        if n >= n_target or len(chosen) >= len(groups) - keep:
            break
        chosen.append(g)
        n += sizes[g]
    return chosen


def describe(names: list[str], limit: int = 10) -> str:
    names = sorted(names)
    more = f", ... (+{len(names) - limit})" if len(names) > limit else ""
    return ", ".join(names[:limit]) + more


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Split CPSAM training data into train/test/eval sets.",
        formatter_class=argparse.ArgumentDefaultsHelpFormatter,
    )
    parser.add_argument("data_dir", type=Path, help="Directory containing image/mask pairs")
    parser.add_argument(
        "--test_fraction", type=float, default=0.1,
        help="Fraction of data reserved for the test set (approximate when grouping)",
    )
    parser.add_argument(
        "--eval_fraction", type=float, default=0.0,
        help="Fraction of data reserved for an optional eval set (0 = disabled)",
    )
    parser.add_argument(
        "--group_by", choices=["file", "stack", "folder"], default="file",
        help="Keep related images in the same split: per file, per exported stack, or per subfolder",
    )
    parser.add_argument(
        "--group_pattern", type=str, default=None,
        help="Regex whose first capture group (or whole match) defines the group of each "
             "image name; overrides --group_by",
    )
    parser.add_argument(
        "--test_groups", type=str, default=None,
        help="Comma-separated groups to use as the test set (instead of a random draw)",
    )
    parser.add_argument("--seed", type=int, default=42, help="Random seed")
    parser.add_argument(
        "--overwrite", action="store_true",
        help="Remove an existing splits/ directory before running",
    )
    args = parser.parse_args()

    data_dir = args.data_dir.resolve()
    if not data_dir.is_dir():
        sys.exit(f"ERROR: '{data_dir}' is not a directory")

    splits_dir = data_dir / "splits"
    if splits_dir.exists():
        if args.overwrite:
            shutil.rmtree(splits_dir)
            print(f"Removed existing '{splits_dir}'")
        else:
            sys.exit(
                f"ERROR: '{splits_dir}' already exists.\nUse --overwrite to replace it."
            )

    print(f"Scanning '{data_dir}' ...")
    pairs = detect_layout(data_dir)
    print(f"Found {len(pairs)} valid pairs")

    if len(pairs) < 2:
        sys.exit("ERROR: need at least 2 pairs to create a split")

    pattern = re.compile(args.group_pattern) if args.group_pattern else None
    if (args.group_by == "folder" and pattern is None
            and all(img.parent == data_dir for img, _ in pairs)):
        sys.exit("ERROR: --group_by folder needs the multi-dataset layout (one subfolder per dataset)")

    # Assign every pair to a group; a group is never split across train/test/eval.
    by_group: dict[str, list[tuple[Path, Path]]] = {}
    for img, mask in pairs:
        by_group.setdefault(group_key(img, args.group_by, pattern), []).append((img, mask))
    sizes = {g: len(v) for g, v in by_group.items()}
    grouping = f"pattern '{args.group_pattern}'" if pattern else args.group_by
    print(f"Grouping: {grouping} -> {len(by_group)} groups")
    if len(by_group) < 2:
        sys.exit("ERROR: all images fall into one group; nothing to split (check the grouping)")

    groups = list(by_group)  # file order, so the default (per-file) split matches earlier versions
    random.seed(args.seed)
    random.shuffle(groups)

    n_total = len(pairs)
    n_eval = round(n_total * args.eval_fraction) if args.eval_fraction > 0 else 0
    if args.test_groups:
        test_groups = [g.strip() for g in args.test_groups.split(",") if g.strip()]
        unknown = [g for g in test_groups if g not in by_group]
        if unknown:
            sys.exit(f"ERROR: unknown test group(s): {', '.join(unknown)}\n"
                     f"Available groups: {describe(list(by_group), limit=50)}")
        rest = [g for g in groups if g not in test_groups]
        eval_groups = draw_groups(rest, sizes, n_eval, keep=1) if n_eval else []
    else:
        eval_groups = draw_groups(groups, sizes, n_eval, keep=2) if n_eval else []
        rest = [g for g in groups if g not in eval_groups]
        n_remaining = sum(sizes[g] for g in rest)
        n_test = max(1, round(n_remaining * args.test_fraction))
        test_groups = draw_groups(rest, sizes, n_test, keep=1)
    train_groups = [g for g in groups if g not in test_groups and g not in eval_groups]
    if n_eval and not eval_groups:
        print("WARNING: too few groups for an eval set; none was created")

    if not train_groups:
        sys.exit("ERROR: not enough data (or groups) for the requested split fractions")
    overlap = (set(train_groups) & set(test_groups)) | (set(train_groups) & set(eval_groups)) \
        | (set(test_groups) & set(eval_groups))
    if overlap:
        sys.exit(f"ERROR: group(s) assigned to two splits: {describe(list(overlap))}")

    split_sets = [("train", train_groups), ("test", test_groups)]
    if eval_groups:
        split_sets.append(("eval", eval_groups))

    for split_name, split_groups in split_sets:
        split_dir = splits_dir / split_name
        split_dir.mkdir(parents=True)
        for g in split_groups:
            for img, mask in by_group[g]:
                link_or_copy(img, split_dir / img.name)
                link_or_copy(mask, split_dir / mask.name)

    for split_name, split_groups in split_sets:
        n = sum(sizes[g] for g in split_groups)
        line = f"{split_name.capitalize()}: {n} images ({100 * n / n_total:.0f} %)"
        if grouping != "file":
            noun = "group" if len(split_groups) == 1 else "groups"
            line += f" from {len(split_groups)} {noun} ({describe(split_groups)})"
        print(line)
    print(f"Splits written to {splits_dir}")


if __name__ == "__main__":
    main()

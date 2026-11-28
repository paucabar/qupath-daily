# QuPath Daily Scripts

[![DOI](https://zenodo.org/badge/DOI/10.5281/zenodo.24628552.svg)](https://doi.org/10.5281/zenodo.24628552)

A collection of [QuPath](https://qupath.github.io/) Groovy scripts used for daily image analysis tasks, including measurement extraction, cell detection, annotation export, and spatial analysis.

---

## Folder Overview

### **basic_measurements/**
Scripts for calculating or cleaning object measurements.
- `add_circularity_and_solidity.groovy`
- `add_imagej_shape_measurements.groovy`
- `add_intensity_measurements.groovy`
- `add_shape_measurements.groovy`
- `clean_measurement_list.groovy`

### **benchmarking/**
Scripts for comparing segmentation results or evaluating model performance.
- `segmentation_metrics.groovy`: accuracy of predicted detections against ground-truth annotations in the current image.
  - One-to-one matching at IoU thresholds 0.50–0.90; TP, FP, FN, precision, recall and F1 per threshold, plus split and merge events.
  - Objects are compared only within the same z-slice and timepoint. Results are per image (combine counts or average F1 across images yourself).

### **cell_analysis/**
Scripts for generating and analyzing cell objects.
- `create_cells_from_annotation_hierarchy.groovy`: turns each cell-outline annotation containing exactly one nucleus annotation into a cell object with intensity and shape measurements; outlines with no nucleus or several are left unchanged and reported.
- `create_cells_from_nuclei_and_cell_mask.groovy`: builds one cell per nucleus when there is no cell counterstain.
  - Each nucleus grows until it meets a neighbouring cell or the edge of a cell mask (e.g. an object from a pixel classifier).
  - The growth only moves through the mask, so a cell never takes cytoplasm that is only close to it across background.
  - It adds intensity and shape measurements, plus a Nucleus/Cytoplasm mean intensity ratio per channel.
  - Nuclei and mask can be detections or annotations; both are replaced by the cells.

### **classification/**
Scripts for classifying objects based on morphology or other measurements.
- `classify_detections_shape_vs_round.groovy`: reclassifies detections by their Circularity measurement into two configurable classes (elongated vs round).

### **cpsam_training/**
Python toolkit for fine-tuning CellPose-SAM on custom annotated data. Unlike the Groovy scripts, this is used outside QuPath in a terminal or Jupyter notebook.

Copy the `training_template/` folder to your experiment project directory, then follow the workflow in the notebook, or see `training_template/README.md` for a step-by-step CLI-only walkthrough (no notebook required):

1. Export annotated pairs from QuPath using `export_annotations/cellpose_training/`
2. Place exported `_img.tif` / `_mask.tif` pairs in `data/` (flat or one subfolder per dataset)
3. Split the data using the **Split data** cell in the notebook, or run `python split_data.py data/` from a terminal
4. Train via notebook (`train_cpsam.ipynb`) or CLI (`python train_cpsam.py --model_name <name>`)
5. The trained model is saved to `models/<model_name>` inside your copied folder

- `training_template/split_data.py` — reproducible train/test/eval splits; flat or multi-dataset layout; `--group_by stack|folder` or `--group_pattern` keeps frames, crops or wells of one source in the same set
- `training_template/train_cpsam.ipynb` — step-by-step notebook; runs `split_data.py` and writes the same loss table and plot as the CLI
- `training_template/train_cpsam.py` — CLI equivalent; saves the loss curve as PNG and CSV
- `training_template/evaluate_models.py` — compares models (and the pretrained baseline) on the test or eval set: average precision at IoU 0.50–0.95 and F1 at 0.5, per image and per dataset

Requires a conda environment with Cellpose 4; see `training_template/README.md` for how to create it.

### **instanseg_training/**
Python helper for training InstanSeg on data exported from QuPath, used outside QuPath like `cpsam_training/`.
- `pack_instanseg_dataset.py`: packs the pairs from `export_annotations/instanseg_training/` into InstanSeg's `<name>_dataset.pth`.
  - It reads the channel names and pixel size from each OME-TIFF and relabels the masks.
  - It splits Train/Validation/Test by source image. Use `--split-csv` for your own split, e.g. by patient.
  - Train with `-d_p <export folder> -data <name> -source "[<name>]"`.

### **detection_extensions/**
Scripts for cell detection using external models and extensions (e.g., StarDist, Cellpose, ImageJ).
- `log_spot_detection.groovy`: multi-scale LoG spot detector for small bright spots (e.g. lipid droplets, puncta), using the ImageJ bundled with QuPath.
  - Spots get the class `Spot` (configurable), with diameter, peak intensity and SNR; each parent gets a spot count and spots per mm².
  - The threshold is relative to each image's own noise, measured separately at each scale.
  - Big bright structures larger than the spot size range are rejected.
  - Optional min/max intensity filter on each spot's peak value in the same channel.
  - It runs in the selected annotations, or the annotations of `targetClassName`, or on the whole image; re-running replaces earlier spots in the region.
- `cpsam_detection_multidimensional.groovy`: Cellpose(-SAM) detection on every z-slice and timepoint of a stack, with a built-in or custom model (BIOP Cellpose extension).
  - Creates a full-image annotation per plane, runs the model on all of them at once, then removes the annotations; each detection keeps its z/t position.
  - Tested with QuPath 0.7.0 + qupath-extension-cellpose 0.12.1 on a time-lapse: each timepoint is segmented separately (the frame-0 bug seen with earlier extension versions in QuPath 0.7.0 does not occur).
  - Results can depend on the tile size, especially for small or sparse objects. A tile larger than the image (`.tileSize(2048)`, if GPU memory allows) reproduces whole-image Cellpose run in Python.
- `instanseg_detection.groovy`: InstanSeg detection with a custom or downloaded model folder (rdf.yaml + instanseg.pt).
  - Input channels are given by name or index, and the output channel is selectable (e.g. cells only from a nuclei+cells model).
  - It runs in the region annotations of a class, or in the selected annotations, or on the whole image.
  - Objects already inside a region are replaced by the new ones (the extension clears each region's children).
  - Requires qupath-extension-instanseg 0.1.6 (tested in QuPath 0.7.0).
- `imagej_threshold_detection_on_annotations.groovy` — thresholds a channel with an ImageJ automatic method and adds the thresholded area inside each target annotation as a new annotation (2D)
- `stardist_fluorescence_cell_detection.groovy` — StarDist nucleus/cell detection on the whole image (or only in the selected annotations); other objects are left untouched
- `stardist_fluorescence_cell_detection_with_preprocessing.groovy` — the same with a square-root preprocessing step
- `stardist_fluorescence_cell_detection_zstack.groovy` — StarDist detection on every z-slice and timepoint, each plane separately
- `stardist_fluorescence_detection_on_annotations.groovy` — StarDist nucleus detection inside the annotations of one class
- StarDist scripts were tested with qupath-extension-stardist 0.6.0 in QuPath 0.7.0.

### **export_annotations/**
Scripts for exporting annotations, masks, or training labels.

- **cellpose_training/**
  - `export_labels_for_cellpose.groovy`: one image/mask pair per single-plane image (stacks are skipped with a message).
  - `export_labels_for_cellpose_all_zslices_and_timepoints.groovy`: one pair per plane (z/t). By default (`skipEmptyPlanes = true`) planes without matching annotations are skipped, so partially annotated time-lapses do not add empty masks (which would teach the model that those planes are background).
  - `export_labels_for_cellpose_current_zslice_and_timepoint.groovy`: the plane shown in the viewer only (needs the QuPath GUI).
  - `export_labels_for_cellpose_training_regions.groovy` — exports one image/mask pair per "Training"-classified region annotation, instance-labeling only the objects inside each region (2D only)
- **instanseg_training/**
  - `export_labels_for_instanseg_training_regions.groovy`: the InstanSeg version of the Cellpose training-regions export.
    - Writes the image as OME-TIFF, so the channel names and pixel size are kept.
    - Channels are chosen by name.
    - Labels can come from annotations or detections of one or more classes.
    - Large regions can be cut into tiles that lie fully inside them.
    - Pack the output with `instanseg_training/pack_instanseg_dataset.py`.
- **geojson/**
  - `export_geojson.groovy` — the image at full resolution and all its objects as GeoJSON (coordinates in full-resolution pixels)
- **individualized_annotations/**
  - `export_binary_mask_bounding_boxes.groovy` — one binary mask per annotation, cropped to its bounding box, containing only that annotation
  - `export_binary_mask_multichannel.groovy` — a multichannel label image with one channel per annotation
- **semantic_training/**
  - `export_semantic_labels.groovy` — multi-class label export of a single-plane image (one value per class)
  - `export_semantic_labels_regions.groovy` — multi-class label export per unclassified-annotation region, single plane
  - `export_semantic_labels_zstack.groovy` — single-class label export per z-slice/timepoint (planes without annotations skipped by default), with an optional border/boundary label to separate touching instances downstream

### **import_annotations/**
Scripts for importing external data (e.g. model predictions) as annotations.
- `import_predicted_labels_as_annotations.groovy` — imports a prediction/label image as annotations for curation; per-class threshold-based ROI extraction via ImageJ, auto-detects XY downsample mismatches, and skips images that already have curated annotations of the target class(es); z-stacks and time-lapses are supported when the prediction has the same number of planes

### **name_and_format_utilities/**
Scripts for renaming or reformatting project entries and image files.
- `convert_to_pyramidal_ome_tiff.groovy` — converts the image to a pyramidal, tiled, lossless (ZLIB) OME-TIFF, so non-pyramidal exports (e.g. Leica `*_Merged.ome.tif`) open fast; optionally sets the channel names first; each series of a multi-series file (.lif, .czi) gets its own output; existing outputs are skipped
- `rename_project_images.groovy` — renames project entries by combining the parent folder name and filename, stripping the file extension and an optional folder-name suffix

### **object_filtering/**
Scripts for removing objects that fail a measurement-based or spatial criterion.
- `filter_detections_by_measurement.groovy` — removes detections whose value for a given measurement (e.g. Circularity) falls outside a configurable threshold
- `remove_annotations_at_image_boundaries.groovy` — removes annotations of a class that touch or are within a set distance of the image border (all z-slices/timepoints), e.g. objects cut by the edge of the field
- `remove_detections_at_image_boundaries.groovy` — the same for detections

### **sholl_analysis/**
- `sholl_analysis.groovy` — Sholl profile of annotation outlines (e.g. a traced neuron): crossings per radius around a centre point (child point annotation, or automatic), with maximum, critical radius, mean and sum; radii in pixels, critical radius also in µm when calibrated

### **skeleton_analysis/**
Scripts for analyzing skeletonized structures via ImageJ.
- `analyze_skeleton.groovy` — skeletonises each annotation and measures branches, junctions, endpoints, branch lengths and the longest shortest path (definitions as in Fiji's AnalyzeSkeleton); lengths in pixels, plus µm when calibrated

### **spatial_relationships/**
Scripts for computing distances, relationships, or reference-based measurements.
- `add_centroid_relative_to_parent_rectangle.groovy` — adds each detection's centroid (calibrated) using its rectangle parent's top-left corner as the origin; detections with a non-rectangle parent or no parent are skipped
- `add_reference_centroid_xy.groovy` — adds the centroid of a single reference annotation (e.g. a landmark) to each target annotation, in calibrated units
- `distance_to_nearest_objects.groovy` — edge-to-edge distance from each annotation to the nearest annotation of another class on the same plane (0 if touching, NaN if none)
- `is_in_object.groovy` — 0/1 measurement: whether each annotation lies completely inside (or, optionally, touches) an annotation of another class
- `peripheral_overlap_with_class.groovy` — for each detection, measures the % of a band along its boundary (configurable inner/outer width, core excluded) covered by objects of a given class, e.g. objects created from a thresholder

### **utilities/**
General-purpose helper scripts for managing channels, annotations, or calibration.
- `annotations_to_detections.groovy` — keeps class, name and measurements
- `change_channel_names.groovy`
- `change_channel_names_nchannel_variable.groovy` — sets channel names for images with either 3 or 4 channels
- `detections_to_annotations.groovy` — keeps class, name and measurements (cells become their outline)
- `expand_or_erode_annotations.groovy` — replaces annotations with a dilated (positive) or eroded (negative) version, keeping the original classification and parent nesting; by default respects the parent annotation's boundary (or image bounds, if none) so erosion doesn't recede from it and dilation doesn't cross it
- `fill_annotations.groovy`
- `prepend_folder_to_entry_name.groovy` — prepends the parent folder name to each project entry name
- `remove_annotations.groovy`
- `remove_detections.groovy`
- `set_pixel_calibration.groovy` — sets the pixel size (µm) of images without calibration
- `set_project_classes.groovy` — sets the available classification classes for the project (needs the QuPath GUI)
- `square_annotation_from_point.groovy` — converts point annotations into square annotations centered on each point, keeping the original classification (size in pixels, unaffected by calibration)

---

## Usage

These scripts can be run directly within **QuPath's Script Editor**:

1. Open QuPath → `Automate → Show script editor`
2. Load the desired `.groovy` file.
3. Adjust the parameters in the configuration block at the top of the script.
4. Run (`Ctrl/Cmd + R`) or `Run for project`.

Most scripts also run headless, e.g. `"QuPath-0.7.0 (console).exe" script -p project.qpproj -s script.groovy`
(`-s` saves the changes to the objects). Scripts that need the viewer or the GUI say so in their header.
Extensions used by some scripts (Cellpose, StarDist, InstanSeg) must be installed in QuPath; for Cellpose, a
headless run also needs the Python path set in the script (`CellposeSetup.getInstance().setCellposeSAMPythonPath(...)`),
because the GUI preference is not loaded.

### Configuration convention

All scripts expose their parameters in a clearly marked block at the top:

```groovy
// ── Configuration ────────────────────────────────────────────────────────────
def targetClassName = "YOUR_CLASS_NAME"  // class name, null (all), or "" (unclassified)
// ─────────────────────────────────────────────────────────────────────────────
```

For scripts that filter by annotation class, `targetClassName` accepts three forms:

| Value | Behaviour |
|---|---|
| `"ClassName"` | objects of that class only |
| `null` | all objects, regardless of class |
| `""` | unclassified objects only |

Detection scripts (StarDist, Cellpose) follow their own parameter convention and are not covered by this pattern.

---

## Acknowledgments

These scripts build upon the QuPath scripting API and community examples:

- `detection_extensions/cpsam_detection_multidimensional.groovy` is adapted from the Cellpose detection template of the [BIOP qupath-extension-cellpose](https://github.com/BIOP/qupath-extension-cellpose).
- The StarDist scripts are adapted from the StarDist script template in the [QuPath documentation](https://qupath.readthedocs.io/en/stable/docs/deep/stardist.html) (Pete Bankhead).
- The label-image exports are based on the QuPath documentation example for [exporting labelled images](https://qupath.readthedocs.io/en/stable/docs/advanced/exporting_annotations.html).
- The image-border filters follow an approach by Pete Bankhead ([image.sc thread](https://forum.image.sc/t/remove-detected-objects-touching-annotations-border/49053)).
- `skeleton_analysis/analyze_skeleton.groovy` reimplements the measurements of Fiji's AnalyzeSkeleton (Arganda-Carreras et al., 2010).

## Citation

If you use these scripts, please cite the archived release on Zenodo: use **"Cite this repository"** on GitHub (it reads `CITATION.cff`) or the DOI of the release you used.

## License

Released under the [MIT License](LICENSE).

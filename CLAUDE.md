# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project overview

FunASR is an end-to-end speech recognition toolkit by Alibaba DAMO Academy, ~87K lines of Python in the core `funasr/` package plus a multi-language runtime SDK (`runtime/`, 49MB). It covers ASR, VAD, punctuation restoration, speaker diarization, emotion recognition, keyword spotting, and LLM-based ASR.

## Common commands

```bash
# Install in editable mode
pip install -e .

# Run all tests
python tests/run_test.py --test_dir tests --pattern "test_*.py"

# Run a single test file
python tests/run_test.py --pattern "test_asr_inference_pipeline.py"

# List all tests without executing
python tests/run_test.py --list_tests

# Training (Hydra config, python API)
funasr-train --config-name template.yaml model=Paraformer ...

# Inference (CLI or python API)
funasr --model iic/speech_paraformer-large_asr_nat-zh-cn-16k-common-vocab8404-pytorch --input audio.wav

# Code formatting
black --line-length=100 funasr/
```

## Architecture

### Registration system — the backbone of the framework

`funasr/register.py` defines `tables` (a global `RegisterTables` instance), the IoC container. Every component — models, frontends, encoders, decoders, tokenizers, datasets, samplers — registers itself via `@tables.register("table_name", "key")`. The `"key"` becomes the lookup name used in config files. Models auto-register at import time because `funasr/__init__.py` calls `import_submodules(__name__)`, which recursively imports every subpackage (errors are silently ignored for optional dependencies).

Key registration tables: `model_classes`, `frontend_classes`, `encoder_classes`, `decoder_classes`, `predictor_classes`, `tokenizer_classes`, `dataset_classes`, `dataloader_classes`, `batch_sampler_classes`, `normalize_classes`, `specaug_classes`, `stride_conv_classes`, `joint_network_classes`, `index_ds_classes`.

Pattern for adding a new model: create a directory under `funasr/models/`, write a class with `@tables.register("model_classes", "MyModel")`, and it's automatically discovered on import.

### AutoModel — the unified entry point

`funasr/auto/auto_model.py:AutoModel` is the main class users interact with. Its constructor:

1. Calls `build_model()` which downloads config from ModelScope/HuggingFace hub (unless `model` is a local path), instantiates the registered model class, and loads pretrained weights.
2. Conditionally builds VAD, punctuation, and speaker diarization sub-models based on keyword args (`vad_model`, `punc_model`, `spk_model`).
3. `generate()` runs the full pipeline: audio loading → VAD segmentation → ASR inference → punctuation → speaker labeling → timestamp generation.

### Training flow

1. `funasr/bin/train.py` — entry point. Decorated with `@hydra.main` (Hydra for config management). Takes a model name from kwargs, downloads config/model from hub via `download_model()`, then instantiates `AutoModel`, wraps it in `Trainer`.
2. `funasr/train_utils/trainer.py` — standard PyTorch training loop with DDP/FSDP/FP16 support, gradient accumulation, W&B logging, checkpoint saving/averaging.
3. Each model directory contains a `template.yaml` — the Hydra config for that architecture, specifying encoder/decoder/frontend/tokenizer classes by their registration keys.

### Model structure pattern

Each model directory under `funasr/models/<name>/` typically contains:
- `model.py` — main model class registered with `@tables.register("model_classes", "ModelName")`
- `__init__.py` — often empty (registration happens via recursive import)
- `template.yaml` — Hydra training config (for trainable models)
- Additional files for encoders, decoders, CIF predictors, beam search, etc.

### Runtime SDK

`runtime/` contains production deployment code in 7+ languages. The Python runtime servers (`runtime/python/`) support HTTP, WebSocket, and gRPC serving. C++ inference uses ONNX Runtime or LibTorch. The Java/C#/Go/Android/iOS/HTML5 directories are client SDKs for connecting to these services.

### Key patterns

- **Lazy imports**: Heavy dependencies (transformers, torch, wandb) are imported inside functions with `try/except` guards. Don't add top-level imports of optional deps.
- **Hydra configs**: Training and inference both use Hydra/Omegaconf. Config files are YAML. The `model` key in config determines which registered class gets instantiated.
- **Device handling**: `device` kwarg flows through AutoModel → model. Supports `"cuda"`, `"cpu"`, and NPU (`torch_npu`).
- **Hub download**: `funasr/download/download_model_from_hub.py` handles fetching models from ModelScope (default) or HuggingFace. The `hub` kwarg can be `"ms"` or `"hf"`.

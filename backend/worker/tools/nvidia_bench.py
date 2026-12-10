"""Compare NVIDIA's free vision models against our Gemini metadata, on the OWNER'S PC only.

NVIDIA's free NIM endpoints are licensed for prototyping/testing — never the live worker, never a GitHub secret
(docs/research/free-ai-providers.md). This script reads NVIDIA_API_KEY from the local shell and runs the same
metadata prompt we use for Gemini against one picture, so the two can be compared on the same image.

Usage (from backend/worker, with the worker venv active and NVIDIA_API_KEY set in your shell):
    python -m tools.nvidia_bench path/to/picture.jpg
    python -m tools.nvidia_bench picture.jpg --model nvidia/nemotron-3.5-super-vl-120b-a12b
"""
from __future__ import annotations

import argparse
import json
import os
import sys
from pathlib import Path

from stickerworker.ai.metadata import MetadataClient
from stickerworker.imaging.decode import decode_image, vision_jpeg

NVIDIA_BASE_URL = "https://integrate.api.nvidia.com/v1"
DEFAULT_MODEL = "meta/llama-3.2-11b-vision-instruct"  # a vision model NVIDIA lists; swap with --model to compare


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="Run our metadata prompt through an NVIDIA vision model (PC only).")
    ap.add_argument("image", help="path to a picture to label")
    ap.add_argument("--model", default=DEFAULT_MODEL)
    ap.add_argument("--base-url", default=NVIDIA_BASE_URL)
    args = ap.parse_args(argv)

    key = os.environ.get("NVIDIA_API_KEY")
    if not key:
        print("Set NVIDIA_API_KEY in your shell (never a GitHub secret — NVIDIA free tier is test-only).",
              file=sys.stderr)
        return 2
    path = Path(args.image)
    if not path.is_file():
        print(f"no such file: {path}", file=sys.stderr)
        return 2

    jpeg = vision_jpeg(decode_image(path.read_bytes()).image)
    client = MetadataClient(key, base_url=args.base_url, model=args.model, provider="nvidia")
    meta = client.describe(jpeg, context={})
    print(json.dumps(meta.to_json(), ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

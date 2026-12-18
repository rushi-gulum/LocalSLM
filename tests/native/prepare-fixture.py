"""Prepare a tiny chat-template fixture for tests, never for measuring answer quality."""
import argparse
import hashlib
import pathlib
import subprocess
import sys
import urllib.request

parser = argparse.ArgumentParser()
parser.add_argument("--directory", type=pathlib.Path, default=pathlib.Path("build/native-fixtures"))
parser.add_argument("--download", action="store_true", help="Explicitly allow downloading the pinned 1.2 MB test model")
args = parser.parse_args()
args.directory.mkdir(parents=True, exist_ok=True)
source = args.directory / "stories260K.gguf"
if args.download and not source.exists():
    urllib.request.urlretrieve(
        "https://huggingface.co/ggml-org/models/resolve/499bc8821c6b12b4e53c5bffcb21ec206f212d81/tinyllamas/stories260K.gguf", source)
expected = "270cba1bd5109f42d03350f60406024560464db173c0e387d91f0426d3bd256d"
if hashlib.file_digest(source.open("rb"), "sha256").hexdigest() != expected:
    raise SystemExit("Test fixture checksum mismatch")
root = pathlib.Path(__file__).resolve().parents[2]
subprocess.run([sys.executable, str(root / "app/src/main/cpp/llama.cpp/gguf-py/gguf/scripts/gguf_new_metadata.py"),
                str(source), str(args.directory / "stories260K-chat.gguf"), "--chat-template-file",
                str(root / "tests/native/chat-template.jinja"), "--force"], check=True)

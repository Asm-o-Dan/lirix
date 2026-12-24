import json
import subprocess
from pathlib import Path

import pytest

HERE = Path(__file__).resolve().parent
GOLDEN = HERE.parent.parent / "lrc-hub" / "test" / "golden" / "lrc_hub_golden_v1.json"


@pytest.fixture(scope="session")
def golden():
    return json.loads(GOLDEN.read_text(encoding="utf-8"))


@pytest.fixture()
def local_hub():
    process = subprocess.Popen(["node", "--disable-warning=ExperimentalWarning", str(HERE / "local_hub.mjs")],
                               stdout=subprocess.PIPE, text=True)
    try:
        yield f"http://127.0.0.1:{int(process.stdout.readline())}"
    finally:
        process.kill()
        process.wait()

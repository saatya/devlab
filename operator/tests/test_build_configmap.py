import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from featureflags_operator import build_configmap  # noqa: E402


def test_flags_become_env_style_keys_and_json():
    cm = build_configmap("checkout-flags", "orders-dev", {"new-checkout": True, "beta": False}, owner="checkout")
    assert cm["metadata"]["namespace"] == "orders-dev"
    assert cm["data"]["FLAG_NEW_CHECKOUT"] == "true"
    assert cm["data"]["FLAG_BETA"] == "false"
    assert json.loads(cm["data"]["flags.json"]) == {"beta": False, "new-checkout": True}


def test_output_is_deterministic_so_reconcile_is_idempotent():
    a = build_configmap("x", "ns", {"b": True, "a": False}, owner="o")
    b = build_configmap("x", "ns", {"a": False, "b": True}, owner="o")
    assert a == b

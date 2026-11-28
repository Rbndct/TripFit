import json
import os
from unittest import mock

FIXTURES = os.path.join(os.path.dirname(__file__), "fixtures")


def load(name):
    with open(os.path.join(FIXTURES, name), encoding="utf-8") as handle:
        return json.load(handle)


def response(payload):
    fake = mock.Mock()
    fake.json.return_value = payload
    return fake

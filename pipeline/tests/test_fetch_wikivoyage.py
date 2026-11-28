import unittest
from unittest import mock

from pipeline import fetch_wikivoyage
from pipeline.tests._helpers import load, response


class FetchListingsTest(unittest.TestCase):
    def _fetch(self, payload):
        with mock.patch.object(fetch_wikivoyage.http_client, "get",
                               return_value=response(payload)):
            return fetch_wikivoyage.fetch_listings("Tokyo")

    def test_keeps_only_listings_with_valid_coordinates(self):
        places = self._fetch(load("wikivoyage_parse.json"))
        self.assertEqual([p["name"] for p in places], ["Senso-ji"])

    def test_maps_fields(self):
        (place,) = self._fetch(load("wikivoyage_parse.json"))
        self.assertEqual(place["category"], "see")
        self.assertEqual((place["lat"], place["lng"]), (35.71, 139.79))
        self.assertEqual(place["address"], "Asakusa")
        self.assertEqual(place["description"], "Old temple")
        self.assertEqual(place["sources_json"]["wikivoyage"]["page"], "Tokyo")

    def test_api_error_gives_no_places(self):
        self.assertEqual(self._fetch({"error": {"code": "missingtitle"}}), [])


if __name__ == "__main__":
    unittest.main()

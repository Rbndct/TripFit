import unittest
from unittest import mock

from pipeline import fetch_opentripmap
from pipeline.tests._helpers import load, response


class FetchPoisTest(unittest.TestCase):
    def test_without_api_key_makes_no_request_and_returns_empty(self):
        with mock.patch.dict("os.environ", {}, clear=True), \
                mock.patch.object(fetch_opentripmap.http_client, "get") as get:
            self.assertEqual(fetch_opentripmap.fetch_pois(35.6, 139.7), [])
        get.assert_not_called()

    def test_parses_named_items_and_skips_blank_names(self):
        with mock.patch.dict("os.environ", {"OPENTRIPMAP_API_KEY": "test-key"}), \
                mock.patch.object(fetch_opentripmap.http_client, "get",
                                  return_value=response(load("opentripmap_radius.json"))) as get:
            places = fetch_opentripmap.fetch_pois(35.6, 139.7)
        self.assertEqual(get.call_args.kwargs["params"]["apikey"], "test-key")
        self.assertEqual([p["name"] for p in places], ["Tokyo Tower", "Quiet Shrine"])

    def test_maps_category_rating_and_ids(self):
        with mock.patch.dict("os.environ", {"OPENTRIPMAP_API_KEY": "k"}), \
                mock.patch.object(fetch_opentripmap.http_client, "get",
                                  return_value=response(load("opentripmap_radius.json"))):
            tower, shrine = fetch_opentripmap.fetch_pois(35.6, 139.7)
        self.assertEqual(tower["category"], "towers")
        self.assertEqual((tower["lat"], tower["lng"]), (35.6586, 139.7454))
        self.assertEqual(tower["rating"], 3)
        self.assertEqual(tower["wikidata_id"], "Q11315")
        self.assertEqual(tower["osm_id"], "way/9")
        self.assertIsNone(shrine["category"])
        self.assertIsNone(shrine["wikidata_id"])


if __name__ == "__main__":
    unittest.main()

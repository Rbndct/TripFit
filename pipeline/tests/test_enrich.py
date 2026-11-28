import unittest
from unittest import mock

from pipeline import enrich
from pipeline.config import HIDDEN_GEM_MAX_SITELINKS
from pipeline.tests._helpers import load, response


class EnrichTest(unittest.TestCase):
    # Places always carry sources_json (every adapter sets it); enrich() raises KeyError without it.

    def test_place_without_wikidata_id_is_untouched_and_makes_no_call(self):
        with mock.patch.object(enrich.fetch_wikidata, "fetch_sitelink_count") as count:
            place = {"name": "x"}
            self.assertEqual(enrich.enrich(place), {"name": "x"})
        count.assert_not_called()

    def test_adds_description_image_and_sitelink_count(self):
        with mock.patch.object(enrich.fetch_wikidata, "fetch_sitelink_count",
                               return_value=(2, "Tokyo Tower")), \
                mock.patch.object(enrich.http_client, "get",
                                  return_value=response(load("wikipedia_summary.json"))):
            place = enrich.enrich({"name": "Tokyo Tower", "wikidata_id": "Q11315", "sources_json": {}})
        self.assertEqual(place["description"], "A lattice tower.")
        self.assertEqual(place["image_url"], "http://img/tt.jpg")
        self.assertEqual(place["sources_json"]["wikidata"]["sitelink_count"], 2)

    def test_hidden_gem_flag_follows_the_sitelink_threshold(self):
        for count, expected in ((0, False), (1, True), (HIDDEN_GEM_MAX_SITELINKS, True),
                                (HIDDEN_GEM_MAX_SITELINKS + 1, False)):
            with mock.patch.object(enrich.fetch_wikidata, "fetch_sitelink_count",
                                   return_value=(count, None)):
                place = enrich.enrich({"wikidata_id": "Q1", "sources_json": {}})
            self.assertEqual(place["is_hidden_gem"], expected, count)

    def test_existing_description_skips_the_wikipedia_call(self):
        with mock.patch.object(enrich.fetch_wikidata, "fetch_sitelink_count",
                               return_value=(2, "T")), \
                mock.patch.object(enrich.http_client, "get") as get:
            place = enrich.enrich({"wikidata_id": "Q1", "description": "mine", "sources_json": {}})
        get.assert_not_called()
        self.assertEqual(place["description"], "mine")

    def test_sitelink_failure_returns_the_place_unchanged(self):
        with mock.patch.object(enrich.fetch_wikidata, "fetch_sitelink_count",
                               side_effect=RuntimeError("boom")):
            place = enrich.enrich({"wikidata_id": "Q1", "sources_json": {}})
        self.assertNotIn("is_hidden_gem", place)

    def test_wikipedia_failure_keeps_the_flag_without_a_description(self):
        with mock.patch.object(enrich.fetch_wikidata, "fetch_sitelink_count",
                               return_value=(1, "T")), \
                mock.patch.object(enrich.http_client, "get", side_effect=RuntimeError("down")):
            place = enrich.enrich({"wikidata_id": "Q1", "sources_json": {}})
        self.assertTrue(place["is_hidden_gem"])
        self.assertNotIn("description", place)

    def test_enrich_all_maps_every_place(self):
        self.assertEqual(enrich.enrich_all([{"name": "a"}, {"name": "b"}]),
                         [{"name": "a"}, {"name": "b"}])


if __name__ == "__main__":
    unittest.main()

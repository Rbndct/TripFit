import unittest
from unittest import mock

from pipeline import fetch_wikidata
from pipeline.tests._helpers import load, response


class FetchCandidatesTest(unittest.TestCase):
    def _fetch(self):
        with mock.patch.object(fetch_wikidata.http_client, "get",
                               return_value=response(load("wikidata_sparql.json"))) as get:
            return fetch_wikidata.fetch_candidates(35.68, 139.76), get

    def test_keeps_only_rows_with_a_label_and_a_valid_point(self):
        places, _ = self._fetch()
        self.assertEqual([p["name"] for p in places], ["Tokyo Tower"])

    def test_swaps_wkt_order_into_lat_lng_and_extracts_the_qid(self):
        (tower,), _ = self._fetch()
        self.assertEqual((tower["lat"], tower["lng"]), (35.6586, 139.7454))
        self.assertEqual(tower["wikidata_id"], "Q11315")

    def test_query_carries_the_centre_point(self):
        _, get = self._fetch()
        self.assertIn("Point(139.76 35.68)", get.call_args.kwargs["params"]["query"])


class SitelinkCountTest(unittest.TestCase):
    def test_returns_count_and_english_title(self):
        with mock.patch.object(fetch_wikidata.http_client, "get",
                               return_value=response(load("wikidata_entity.json"))):
            self.assertEqual(fetch_wikidata.fetch_sitelink_count("Q11315"), (2, "Tokyo Tower"))

    def test_unknown_entity_gives_zero_and_no_title(self):
        with mock.patch.object(fetch_wikidata.http_client, "get",
                               return_value=response({"entities": {}})):
            self.assertEqual(fetch_wikidata.fetch_sitelink_count("Q1"), (0, None))


class ParsePointTest(unittest.TestCase):
    def test_rejects_non_point_text(self):
        self.assertIsNone(fetch_wikidata._parse_point("LineString(1 2)"))
        self.assertEqual(fetch_wikidata._parse_point("Point(1.5 2.5)"), (1.5, 2.5))


if __name__ == "__main__":
    unittest.main()

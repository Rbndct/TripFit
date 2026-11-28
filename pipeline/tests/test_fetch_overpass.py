import unittest
from unittest import mock

from pipeline import fetch_overpass
from pipeline.tests._helpers import load, response

BBOX = {"south": 35.5, "north": 35.8, "west": 139.6, "east": 139.9}


class ParseElementsTest(unittest.TestCase):
    def test_keeps_named_places_with_coordinates_only(self):
        places = fetch_overpass.parse_elements(load("overpass_elements.json")["elements"])
        self.assertEqual([p["name"] for p in places], ["Senso-ji", "Hibiya Park"])

    def test_node_uses_lat_lon_and_way_uses_center(self):
        senso, hibiya = fetch_overpass.parse_elements(load("overpass_elements.json")["elements"])
        self.assertEqual((senso["lat"], senso["lng"]), (35.71, 139.79))
        self.assertEqual((hibiya["lat"], hibiya["lng"]), (35.67, 139.75))
        self.assertEqual(hibiya["osm_id"], "way/2")

    def test_category_and_address(self):
        senso, hibiya = fetch_overpass.parse_elements(load("overpass_elements.json")["elements"])
        self.assertEqual(senso["category"], "attraction")
        self.assertEqual(senso["address"], "2-3-1 Asakusa")
        self.assertEqual(hibiya["category"], "yes")
        self.assertIsNone(hibiya["address"])

    def test_limit_caps_the_scanned_elements(self):
        places = fetch_overpass.parse_elements(load("overpass_elements.json")["elements"], limit=1)
        self.assertEqual(len(places), 1)


class FetchPoisTest(unittest.TestCase):
    def test_posts_one_batched_query_and_parses_the_reply(self):
        with mock.patch.object(fetch_overpass.http_client, "post",
                               return_value=response(load("overpass_elements.json"))) as post:
            places = fetch_overpass.fetch_pois(BBOX)
        self.assertEqual(post.call_count, 1)
        query = post.call_args.kwargs["data"]["data"]
        self.assertIn("(35.5,139.6,35.8,139.9)", query)
        self.assertEqual(len(places), 2)

    def test_missing_elements_key_gives_no_places(self):
        with mock.patch.object(fetch_overpass.http_client, "post", return_value=response({})):
            self.assertEqual(fetch_overpass.fetch_pois(BBOX), [])


if __name__ == "__main__":
    unittest.main()

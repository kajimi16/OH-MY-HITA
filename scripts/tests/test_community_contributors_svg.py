"""Unit tests for scripts/generate_contributors_svg.py."""

import base64
import unittest
import urllib.error
import xml.etree.ElementTree as ET
from scripts.generate_contributors_svg import (
    DEFAULT_AVATAR_SIZE,
    DEFAULT_COLUMNS,
    DEFAULT_GAP,
    MAX_PAGES,
    PER_PAGE,
    detect_image_mime,
    deterministic_color,
    fetch_avatar_data_uri,
    fetch_contributors,
    render_contributors_svg,
    resolve_avatar_url,
)

SVG_NS = "{http://www.w3.org/2000/svg}"


class ContributorsSvgTest(unittest.TestCase):
    def test_filters_bots_deduplicates_case_insensitively_and_sorts(self):
        raw_page = [
            {"id": 1, "login": "Alice", "type": "User", "contributions": 5},
            {"id": 2, "login": "dependabot[bot]", "type": "Bot", "contributions": 99},
            {"id": 3, "login": "custom-ci[bot]", "type": "User", "contributions": 50},
            {"id": 4, "login": "org-app", "type": "Organization", "contributions": 20},
            {"id": 5, "login": "bob", "type": "User", "contributions": 12},
            {"id": 6, "login": "alice", "type": "User", "contributions": 8},
            {"id": 7, "login": "Charlie", "type": "User", "contributions": 12},
        ]

        requested_urls = []

        def fake_fetcher(url, auth_header):
            requested_urls.append((url, auth_header))
            return raw_page

        result = fetch_contributors("kajimi16/OH-MY-HITA", fetcher=fake_fetcher)
        self.assertEqual(len(requested_urls), 1)
        self.assertEqual([c["login"] for c in result], ["bob", "Charlie", "alice"])
        self.assertEqual([c["contributions"] for c in result], [12, 12, 8])

    def test_pagination_stops_at_max_pages_or_short_page(self):
        pages_called = []

        def fake_multi_page(url, _auth):
            page_num = int(url.split("page=")[-1])
            pages_called.append(page_num)
            if page_num <= 2:
                return [
                    {
                        "id": page_num * 1000 + i,
                        "login": f"user-{page_num}-{i:03d}",
                        "type": "User",
                        "contributions": 1000 - (page_num * 100 + i),
                    }
                    for i in range(PER_PAGE)
                ]
            return [
                {"id": 9999, "login": "tail-user", "type": "User", "contributions": 1}
            ]

        result = fetch_contributors("kajimi16/OH-MY-HITA", fetcher=fake_multi_page)
        self.assertEqual(pages_called, [1, 2, 3])
        self.assertEqual(len(result), 2 * PER_PAGE + 1)

        capped_calls = []

        def always_full_page(url, _auth):
            page_num = int(url.split("page=")[-1])
            capped_calls.append(page_num)
            return [
                {
                    "id": page_num * 1000 + i,
                    "login": f"p{page_num}-u{i}",
                    "type": "User",
                    "contributions": 10,
                }
                for i in range(PER_PAGE)
            ]

        capped = fetch_contributors("kajimi16/OH-MY-HITA", fetcher=always_full_page)
        self.assertEqual(capped_calls, list(range(1, MAX_PAGES + 1)))
        self.assertEqual(len(capped), MAX_PAGES * PER_PAGE)

    def test_mime_detection_and_base64_data_uri_embedding(self):
        png_bytes = b"\x89PNG\r\n\x1a\npayload"
        jpeg_bytes = b"\xff\xd8\xff\xe0jpeg"
        webp_bytes = b"RIFF\x00\x00\x00\x00WEBPvp8"

        self.assertEqual(detect_image_mime(png_bytes), "image/png")
        self.assertEqual(detect_image_mime(jpeg_bytes), "image/jpeg")
        self.assertEqual(detect_image_mime(webp_bytes), "image/webp")
        self.assertEqual(detect_image_mime(b"unknown-bytes", "image/png; charset=utf-8"), "image/png")
        self.assertIsNone(detect_image_mime(b"<html>error</html>", "text/html"))

        uri = fetch_avatar_data_uri(
            {"id": 42, "login": "kajimi16", "avatar_url": "https://example.com/fallback.png"},
            downloader=lambda url: (png_bytes, "application/octet-stream"),
        )
        self.assertEqual(
            uri,
            f"data:image/png;base64,{base64.b64encode(png_bytes).decode('ascii')}",
        )
        self.assertEqual(
            resolve_avatar_url({"login": "noid", "avatar_url": "https://example.com/a.png"}),
            "https://example.com/a.png",
        )

    def test_fallback_initial_circle_when_avatar_download_fails(self):
        def failing_downloader(_url):
            raise urllib.error.URLError("network down")

        self.assertIsNone(
            fetch_avatar_data_uri({"id": 10, "login": "takinoboru"}, downloader=failing_downloader)
        )

        contributors = [
            {"id": 10, "login": "takinoboru", "contributions": 25},
            {"id": 11, "login": "komariChikaA", "contributions": 10},
        ]

        def fake_avatar(item):
            if item["login"] == "takinoboru":
                return None
            return "data:image/png;base64,AAAA"

        svg_text = render_contributors_svg(contributors, avatar_fetcher=fake_avatar)
        root = ET.fromstring(svg_text)

        links = root.findall(f"{SVG_NS}a")
        self.assertEqual(len(links), 2)

        # First contributor falls back to colored circle + uppercase initial text
        first_circles = links[0].findall(f"{SVG_NS}circle")
        first_texts = links[0].findall(f"{SVG_NS}text")
        self.assertEqual(len(first_circles), 2)
        self.assertEqual(first_circles[0].attrib["fill"], deterministic_color("takinoboru"))
        self.assertEqual(first_circles[1].attrib["stroke"], "rgba(128,128,128,0.28)")
        self.assertEqual(len(first_texts), 1)
        self.assertEqual(first_texts[0].text, "T")
        self.assertEqual(len(links[0].findall(f"{SVG_NS}image")), 0)

        # Second contributor embeds base64 image
        second_images = links[1].findall(f"{SVG_NS}image")
        self.assertEqual(len(second_images), 1)
        self.assertEqual(second_images[0].attrib["href"], "data:image/png;base64,AAAA")

    def test_empty_contributors_renders_minimal_valid_svg(self):
        svg_text = render_contributors_svg([])
        root = ET.fromstring(svg_text)
        self.assertEqual(root.tag, f"{SVG_NS}svg")
        self.assertEqual(root.attrib["width"], "0")
        self.assertEqual(root.attrib["height"], "0")
        self.assertEqual(root.attrib["viewBox"], "0 0 0 0")

    def test_multi_row_grid_geometry_over_12_contributors(self):
        contributors = [
            {"id": i + 1, "login": f"dev{i + 1}", "contributions": 100 - i, "data_uri": "data:image/png;base64,AA=="}
            for i in range(15)
        ]
        svg_text = render_contributors_svg(
            contributors,
            columns=DEFAULT_COLUMNS,
            avatar_size=DEFAULT_AVATAR_SIZE,
            gap=DEFAULT_GAP,
        )
        root = ET.fromstring(svg_text)

        expected_width = 12 * 64 + 11 * 12  # 900
        expected_height = 2 * 64 + 1 * 12   # 140
        self.assertEqual(root.attrib["width"], str(expected_width))
        self.assertEqual(root.attrib["height"], str(expected_height))
        self.assertEqual(root.attrib["viewBox"], f"0 0 {expected_width} {expected_height}")

        images = root.findall(f".//{SVG_NS}image")
        self.assertEqual(len(images), 15)

        # 13th contributor (index 12) wraps to row 1, col 0
        self.assertEqual(images[12].attrib["x"], "0")
        self.assertEqual(images[12].attrib["y"], str(64 + 12))

        # 15th contributor (index 14) sits at row 1, col 2
        self.assertEqual(images[14].attrib["x"], str(2 * (64 + 12)))
        self.assertEqual(images[14].attrib["y"], str(64 + 12))

    def test_xml_escaping_for_special_characters_in_login(self):
        contributors = [
            {
                "id": 99,
                "login": 'a&b<c>"d\'e',
                "contributions": 3,
                "data_uri": None,
            }
        ]
        svg_text = render_contributors_svg(contributors, avatar_fetcher=lambda _: None)
        root = ET.fromstring(svg_text)
        link = root.find(f"{SVG_NS}a")
        self.assertIsNotNone(link)
        title = link.find(f"{SVG_NS}title")
        self.assertEqual(title.text, 'a&b<c>"d\'e (3)')
        self.assertTrue(link.attrib["href"].startswith("https://github.com/"))
        self.assertNotIn("<", link.attrib["href"])


if __name__ == "__main__":
    unittest.main()

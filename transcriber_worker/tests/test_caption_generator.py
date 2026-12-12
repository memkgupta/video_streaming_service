import unittest

from src.utils import caption_generator


def chunk(*segments, language="en"):
    return {
        "language": language,
        "segments": [
            {"start": start, "end": end, "text": text}
            for start, end, text in segments
        ],
    }


class TimestampTests(unittest.TestCase):

    def test_srt_format_uses_comma_for_milliseconds(self):
        srt = caption_generator.to_srt([
            {"start": 3723.456, "end": 3725.0, "text": "Later"}
        ])
        self.assertIn("01:02:03,456 --> 01:02:05,000", srt)

    def test_webvtt_format_uses_dot_for_milliseconds(self):
        vtt = caption_generator.to_webvtt([
            {"start": 59.999, "end": 61.5, "text": "Minute boundary"}
        ])
        self.assertTrue(vtt.startswith("WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:0,LOCAL:00:00:00.000"))
        self.assertIn("00:00:59.999 --> 00:01:01.500", vtt)


class CueBuildingTests(unittest.TestCase):

    def test_duplicate_cues_from_retried_chunks_are_removed(self):
        chunks = [
            chunk((0.0, 2.0, "Hello")),
            chunk((0.0, 2.0, "Hello")),
        ]
        cues = caption_generator.build_cues(chunks)
        self.assertEqual(cues, [{"start": 0.0, "end": 2.0, "text": "Hello"}])

    def test_overlapping_cues_are_clamped(self):
        chunks = [
            chunk((0.0, 3.0, "First")),
            chunk((2.5, 5.0, "Second")),
        ]
        cues = caption_generator.build_cues(chunks)
        self.assertEqual(cues[0]["end"], 3.0)
        self.assertEqual(cues[1]["start"], 3.0)
        self.assertEqual(cues[1]["end"], 5.0)

    def test_same_text_repeated_at_chunk_boundary_is_dropped(self):
        chunks = [
            chunk((0.0, 2.0, "Hello")),
            chunk((2.0, 4.0, "Hello")),
        ]
        self.assertEqual(len(caption_generator.build_cues(chunks)), 1)

    def test_empty_transcript_produces_no_cues(self):
        self.assertEqual(caption_generator.build_cues([]), [])
        self.assertEqual(caption_generator.build_cues([chunk()]), [])

    def test_long_cues_are_split(self):
        cues = caption_generator.build_cues([
            chunk((0.0, 20.0, "one two three four five six seven eight nine ten"))
        ])
        self.assertGreater(len(cues), 1)
        self.assertAlmostEqual(cues[0]["start"], 0.0)
        self.assertAlmostEqual(cues[-1]["end"], 20.0)

    def test_webvtt_escapes_markup(self):
        vtt = caption_generator.to_webvtt([
            {"start": 0.0, "end": 1.0, "text": "a < b & c --> d"}
        ])
        self.assertIn("a &lt; b &amp; c -&gt; d", vtt)


class PlaylistTests(unittest.TestCase):

    def test_target_duration_is_an_integer_at_least_the_duration(self):
        playlist = caption_generator.to_hls_playlist(86.42)
        self.assertIn("#EXT-X-TARGETDURATION:87", playlist)
        self.assertIn("#EXTINF:86.420,", playlist)
        self.assertIn("captions.vtt", playlist)
        self.assertIn("#EXT-X-ENDLIST", playlist)

    def test_zero_duration_playlist_is_still_valid(self):
        playlist = caption_generator.to_hls_playlist(0)
        self.assertIn("#EXT-X-TARGETDURATION:1", playlist)
        self.assertIn("#EXTINF:0.001,", playlist)


class LanguageTests(unittest.TestCase):

    def test_most_common_language_wins(self):
        chunks = [
            chunk(language="en"),
            chunk(language="en"),
            chunk(language="hi"),
        ]
        self.assertEqual(caption_generator.detect_language(chunks), "en")

    def test_language_defaults_to_english(self):
        self.assertEqual(caption_generator.detect_language([chunk(language=None)]), "en")


if __name__ == "__main__":
    unittest.main()

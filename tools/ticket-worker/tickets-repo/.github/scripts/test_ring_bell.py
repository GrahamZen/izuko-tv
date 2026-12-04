"""ring_bell.py 的单测 (不连网): python -m unittest discover -s tools/ticket-worker/tickets-repo/.github/scripts"""
import unittest
from datetime import datetime, timezone

import ring_bell as rb


class RingBellTest(unittest.TestCase):
    def test_token_and_digest_match_the_worker_and_the_app(self):
        # 凭证同 Worker 的 tokenFor; 摘要同 app 的 FeedbackBellsTest
        self.assertEqual("2c75f0e28844de7a2e15b2a81853c837", rb.token("test-secret", 7))
        self.assertEqual("2b8c72eca8081ef0", rb.digest("t1"))
        self.assertEqual("40a968c2f2f94465", rb.digest("0123456789abcdef0123456789abcdef"))

    def test_last_action_counts_maintainer_replies_and_closing_only(self):
        comments = [
            {"created_at": "2026-12-01T00:00:00Z", "author_association": "OWNER", "body": "在看了"},
            {"created_at": "2026-12-02T00:00:00Z", "author_association": "OWNER", "body": "<!-- izuko:user-reply -->\n还是黑屏"},
            {"created_at": "2026-12-03T00:00:00Z", "author_association": "NONE", "body": "路过"},
        ]
        self.assertEqual("2026-12-01T00:00:00Z", rb.last_action({"closed_at": None}, comments))
        self.assertEqual("2026-12-04T00:00:00Z", rb.last_action({"closed_at": "2026-12-04T00:00:00Z"}, comments))
        self.assertIsNone(rb.last_action({"closed_at": None}, comments[1:]))

    def test_bells_keep_the_window_newest_first(self):
        now = datetime(2026, 12, 4, tzinfo=timezone.utc)
        rows = rb.bells("test-secret", [(7, "2026-12-01T00:00:00Z"), (8, "2026-10-01T00:00:00Z"), (9, None), (10, "2026-12-03T00:00:00Z")], now)
        self.assertEqual(
            [(rb.digest(rb.token("test-secret", 10)), "2026-12-03T00:00:00Z"), (rb.digest(rb.token("test-secret", 7)), "2026-12-01T00:00:00Z")],
            rows,
        )

    def test_with_bells_replaces_only_its_block(self):
        notes = "应用内通知: 应用读这里的 notices.txt"
        rows = [("2b8c72eca8081ef0", "2026-12-04T10:05:00Z")]
        first = rb.with_bells(notes, rows)
        self.assertEqual(notes + "\n\n<!-- izuko-bells\n2b8c72eca8081ef0 2026-12-04T10:05:00Z\n-->", first)
        # 网页上改过的说明是 CRLF; 换门铃不动别的, 重复写不变
        crlf = first.replace("\n", "\r\n") + "\r\n"
        self.assertEqual(first, rb.with_bells(crlf, rows))
        self.assertEqual(
            notes + "\n\n<!-- izuko-bells\n1c84beeda45cd04d 2026-12-05T00:00:00Z\n-->",
            rb.with_bells(first, [("1c84beeda45cd04d", "2026-12-05T00:00:00Z")]),
        )
        self.assertEqual(notes, rb.with_bells(first, []))
        self.assertEqual("<!-- izuko-bells\n2b8c72eca8081ef0 2026-12-04T10:05:00Z\n-->", rb.with_bells("", rows))


if __name__ == "__main__":
    unittest.main()

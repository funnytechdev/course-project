"""A controlled example of recalculation; no real database or API is implied."""
import unittest


class ReadInvariant(unittest.TestCase):
    def test_recalculation_is_detected(self):
        calls = []
        def scoring():
            calls.append(None)
            return 0 if len(calls)==1 else 100
        saved = {'analysis_id':'1','score':scoring()}
        def wrong_get():
            return {**saved,'score':scoring()}
        def correct_get():
            return dict(saved)
        self.assertNotEqual(wrong_get(),saved)
        before=len(calls)
        self.assertEqual(correct_get(),saved)
        self.assertEqual(correct_get(),saved)
        self.assertEqual(len(calls),before)


if __name__ == '__main__':
    unittest.main()

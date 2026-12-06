import importlib.util
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('news', Path(__file__).parents[1] / 'sync_music_news.py')
n = importlib.util.module_from_spec(spec)
spec.loader.exec_module(n)
NOW = 1796601600

def card(ident='old', date=NOW, author='Source', **kw):
    return dict(id=ident, Title=ident, Description='', ImageURL=[], Important=False, Author=author, Date=date, **kw)

class NewsTests(unittest.TestCase):
    def test_rss_video_not_image(self):
        xml = b'''<rss><channel><item><title>A &amp; B</title><link>https://example.com/a?utm_source=x</link><pubDate>Mon, 07 Dec 2026 00:00:00 GMT</pubDate><description>&lt;p&gt;Summary&lt;/p&gt;</description><enclosure url="https://example.com/v.mp4" type="video/mp4"/></item></channel></rss>'''
        rows = n.parse_feed(xml, 'Source', 'Video', NOW)
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0][0]['ImageURL'], [])
        self.assertEqual(rows[0][0]['SourceURL'], 'https://example.com/a')
        self.assertIn('https://example.com/v.mp4', rows[0][1])
    def test_atom(self):
        xml = b'<feed xmlns="http://www.w3.org/2005/Atom"><entry><title>Release</title><link href="https://example.com/r"/><updated>2026-12-07T00:00:00Z</updated></entry></feed>'
        self.assertEqual(len(n.parse_feed(xml, 'S', 'Release', NOW)), 1)
    def test_reject_missing_dates_and_unsafe_link(self):
        xml = b'<rss><channel><item><title>X</title><link>javascript:evil</link></item></channel></rss>'
        self.assertEqual(n.parse_feed(xml, 'S', 'N', NOW), [])
    def test_preserve_failed_source_original_date(self):
        old = card(date=NOW - 60 * 86400)
        self.assertEqual(n.merge_catalog([old], [], set(), NOW), [old])
    def test_expire_success_source(self):
        self.assertEqual(n.merge_catalog([card(date=NOW-60*86400)], [], {'Source'}, NOW), [])
    def test_remove_synthetic_trends(self):
        self.assertEqual(n.merge_catalog([card('trend_x_social_pulse')], [], set(), NOW), [])
    def test_pinned_date_stable(self):
        c = card(date=NOW+86400);c['Important']=True
        result=n.merge_catalog([c], [], set(), NOW)
        self.assertEqual(result[0]['Date'], NOW)
        self.assertEqual(n.merge_catalog(result, [], set(), NOW+3600), result)
    def test_source_cap(self):
        result=n.merge_catalog([], [card(str(i)) for i in range(80)], {'Source'}, NOW)
        self.assertEqual(len(result), n.PER_SOURCE)
    def test_title_dedupe(self):
        a,b=card('a'),card('b');b['Title']=a['Title']
        self.assertEqual(len(n.merge_catalog([a,b], [], set(), NOW)),1)
    def test_atomic_noop(self):
        with tempfile.TemporaryDirectory() as folder:
            p=Path(folder)/'test';n.atomic_write(p,'x');stamp=p.stat().st_mtime_ns
            n.atomic_write(p,'x');self.assertEqual(p.stat().st_mtime_ns,stamp)
    def test_size_and_url_helpers(self):
        self.assertFalse(n.safe_url('https://user:secret@example.com'))
        self.assertEqual(n.canonical('https://example.com/a?x=1&fbclid=x#b'),'https://example.com/a?x=1')

if __name__ == '__main__':
    unittest.main()

class ExpansionTests(unittest.TestCase):
    def test_mixed_feed_excludes_unrelated_tv(self):
        xml=b'<rss><channel><item><title>New TV drama announced</title><link>https://example.com/tv</link><pubDate>Mon, 07 Dec 2026 00:00:00 GMT</pubDate></item></channel></rss>'
        self.assertEqual(n.parse_feed(xml, 'ANTARA Hiburan', 'Indonesia', NOW), [])
    def test_music_category_can_qualify_artist_title(self):
        xml=b'<rss><channel><item><title>An artist speaks</title><category>Music</category><link>https://example.com/a</link><pubDate>Mon, 07 Dec 2026 00:00:00 GMT</pubDate></item></channel></rss>'
        self.assertEqual(len(n.parse_feed(xml, 'Consequence', 'Discovery', NOW)), 1)
    def test_editorial_categories_not_event_calendar(self):
        self.assertEqual(n.classify('Band umumkan konser', 'News'), 'Live News')
        self.assertEqual(n.classify('Band rilis album', 'Indonesia'), 'Releases News')
        self.assertEqual(n.classify('Album review', 'Reviews'), 'Reviews')
    def test_atom_thumbnail_and_watch_url(self):
        xml=b'<feed xmlns="http://www.w3.org/2005/Atom" xmlns:media="http://search.yahoo.com/mrss/"><entry><title>Performance</title><link href="https://www.youtube.com/watch?v=abc"/><published>2026-12-07T00:00:00Z</published><media:group><media:thumbnail url="https://i.ytimg.com/vi/abc/hqdefault.jpg"/></media:group></entry></feed>'
        rows=n.parse_feed(xml,'Vevo','Videos',NOW)
        self.assertEqual(rows[0][0]['ImageURL'],['https://i.ytimg.com/vi/abc/hqdefault.jpg'])
        self.assertIn('watch?v=abc', rows[0][1])

class PromoterTests(unittest.TestCase):
    def document(self, events):
        import json
        return '<script type="application/ld+json">' + json.dumps(events) + '</script>'
    def event(self, **updates):
        result={'@type':'MusicEvent','name':'Tour X','url':'https://frontiertouringcom.coredna.site/tour-x','startDate':'2027-01-10','location':{'name':'Venue'},'eventStatus':'https://schema.org/EventScheduled'}
        result.update(updates)
        return result
    def test_group_tour_dates_and_official_host(self):
        rows=n.parse_frontier(self.document([self.event(),self.event(startDate='2027-01-12')]),NOW,[])
        self.assertEqual(len(rows),1)
        c,body=rows[0]
        self.assertEqual(c['SourceURL'],'https://www.frontiertouring.com/tour-x')
        self.assertEqual(len(c['EventDates']),2)
        self.assertIn('not the concert date',body)
    def test_past_unknown_host_invalid_dates_rejected(self):
        bad=[self.event(startDate='2020-01-01'),self.event(url='https://evil.example/x'),self.event(startDate='garbage')]
        self.assertEqual(n.parse_frontier(self.document(bad),NOW,[]),[])
    def test_first_seen_stable(self):
        doc=self.document([self.event()]);first=n.parse_frontier(doc,NOW,[])[0][0]
        self.assertEqual(n.parse_frontier(doc,NOW+100,[first])[0][0]['Date'],NOW)
    def test_no_schema_does_not_fake_events(self):
        self.assertEqual(n.parse_frontier('<html>no dates</html>',NOW,[]),[])
    def test_successful_snapshot_retires_missing_listing(self):
        c=card('event_old',author='Frontier Touring',EventDates=['2027-01-10'])
        self.assertEqual(n.merge_catalog([c],[],{'Frontier Touring'},NOW),[])
    def test_failed_snapshot_preserves_upcoming_listing(self):
        c=card('event_old',author='Frontier Touring',EventDates=['2027-01-10'])
        self.assertEqual(n.merge_catalog([c],[],set(),NOW),[c])

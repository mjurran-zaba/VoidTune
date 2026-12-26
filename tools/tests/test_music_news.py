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
    def test_event_items_carry_venue_and_status(self):
        rows=n.parse_frontier(self.document([self.event(),self.event(startDate='2027-01-12',eventStatus='https://schema.org/EventPostponed')]),NOW,[])
        c=rows[0][0]
        self.assertEqual(c['EventItems'],[
            {'Date':'2027-01-10','Venue':'Venue','Status':'EventScheduled'},
            {'Date':'2027-01-12','Venue':'Venue','Status':'EventPostponed'},
        ])
    def test_on_sale_from_offer_availability_starts(self):
        rows=n.parse_frontier(self.document([self.event(offers={'@type':'Offer','availabilityStarts':'2026-12-01T09:00:00+11:00'})]),NOW,[])
        c,body=rows[0]
        self.assertEqual(c['EventItems'][0]['OnSale'],'2026-12-01')
        self.assertIn('On sale from 2026-12-01',body)
    def test_on_sale_earliest_of_list_and_valid_from_fallback(self):
        offers=[{'availabilityStarts':'2026-12-05T09:00:00Z'},{'validFrom':'2026-12-02'}]
        rows=n.parse_frontier(self.document([self.event(offers=offers)]),NOW,[])
        self.assertEqual(rows[0][0]['EventItems'][0]['OnSale'],'2026-12-02')
    def test_on_sale_absent_or_invalid_is_omitted(self):
        rows=n.parse_frontier(self.document([self.event(offers={'availabilityStarts':'soon'})]),NOW,[])
        self.assertNotIn('OnSale',rows[0][0]['EventItems'][0])
        rows=n.parse_frontier(self.document([self.event()]),NOW,[])
        self.assertNotIn('OnSale',rows[0][0]['EventItems'][0])
    def test_duplicate_nodes_merge_earliest_on_sale(self):
        rows=n.parse_frontier(self.document([
            self.event(offers={'availabilityStarts':'2026-12-05'}),
            self.event(offers={'availabilityStarts':'2026-12-03'}),
        ]),NOW,[])
        items=rows[0][0]['EventItems']
        self.assertEqual(len(items),1)
        self.assertEqual(items[0]['OnSale'],'2026-12-03')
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

class ArticleTests(unittest.TestCase):
    def test_paragraphs_not_flattened(self):
        raw='<p>First paragraph with enough actual information.</p><p>Second paragraph with additional details here.</p>'
        self.assertEqual(len(n.article_paragraphs(raw,'Title')),2)
    def test_drop_embeds_and_related(self):
        raw='<p>Main article has enough information to keep.</p><script>evil</script><div class="related"><p>Unrelated story with plenty of words.</p></div><p>Next paragraph is still kept for the reader.</p>'
        parts=n.article_paragraphs(raw,'Title')
        self.assertEqual(len(parts),2)
        self.assertNotIn('evil',' '.join(parts))
    def test_summary_title_byline_tail(self):
        raw='<p>The singer performed a classic song at a public concert in the city. Pope Leo Fans Out to Jennifer Hudson Alex Young</p>'
        result=n.article_paragraphs(raw,'Pope Leo Fans Out to Jennifer Hudson')
        self.assertEqual(result,['The singer performed a classic song at a public concert in the city.'])
    def test_full_feed_content_preferred(self):
        xml=b'<rss xmlns:content="http://purl.org/rss/1.0/modules/content/"><channel><item><title>Title</title><link>https://example.com/a</link><pubDate>Mon, 07 Dec 2026 00:00:00 GMT</pubDate><description>Short summary.</description><content:encoded>&lt;p&gt;First paragraph with enough information here.&lt;/p&gt;&lt;p&gt;Second paragraph with additional information here.&lt;/p&gt;</content:encoded></item></channel></rss>'
        body=n.parse_feed(xml,'Source','News',NOW)[0][1]
        self.assertIn('First paragraph',body)
        self.assertIn('Second paragraph',body)
        self.assertNotIn('Short summary',body)
    def test_bounded_and_no_repeated_paragraph(self):
        raw=''.join('<p>'+str(i)+' '+('A sentence containing source material. '*30)+'</p>' for i in range(20))
        parts=n.article_paragraphs(raw,'Title')
        self.assertLessEqual(sum(map(len,parts)),3000)
        self.assertLessEqual(len(parts),6)

class PolishTests(unittest.TestCase):
    def test_inline_tags_do_not_split_words(self):
        self.assertEqual(n.article_paragraphs('<p>Mus<b>ik</b> Indonesia hadir dengan cerita yang jelas .</p>','X'),['Musik Indonesia hadir dengan cerita yang jelas.'])
    def test_clean_filter_not_undone_by_fallback(self):
        xml=b'<rss><channel><item><title>Title</title><link>https://example.com/a</link><pubDate>Mon, 07 Dec 2026 00:00:00 GMT</pubDate><description>Please click the link below to read the full article.</description></item></channel></rss>'
        c,body=n.parse_feed(xml,'S','News',NOW)[0]
        self.assertNotIn('Please click',body)
        self.assertFalse(body.startswith('#'))
    def test_keep_substantial_older_prose_when_summary_regresses(self):
        old='> Old credit\n\n'+('Substantial original source sentence. '*40)+'\n\n[Sumber: S](https://example.com/a)\n'
        new='> Fresh credit\n\nA short summary only.\n\n[Sumber: S](https://example.com/a)\n'
        result=n.retain_good_prose(old,new)
        self.assertIn('Substantial',result)
        self.assertIn('Fresh credit',result)
        self.assertNotIn('Old credit',result)
    def test_correction_wins(self):
        old='> Credit\n\n'+('Original source sentence. '*60)+'\n\n[Sumber: S](https://example.com/a)'
        new='> Credit\n\nCorrection: story retracted.\n\n[Sumber: S](https://example.com/a)'
        self.assertEqual(n.retain_good_prose(old,new),new)
    def test_quality_penalizes_boilerplate(self):
        self.assertGreater(n.prose_quality(['An informative and complete sentence.']),n.prose_quality(['Subscribe and sign up. '*20]))
    def test_japanese_and_broken_html(self):
        parts=n.article_paragraphs('<p>日本の音楽公演について正式な発表がありました。開催日時と会場の案内があります。<p>Informasi konser Indonesia tersedia dari sumber resmi.', 'Title')
        self.assertEqual(len(parts),2)
        self.assertIn('日本',parts[0])
    def test_repeated_title_inside_normal_sentence_preserved(self):
        text='In this detailed interview the artist discusses the song titled A New Song with fans.'
        self.assertEqual(n.article_paragraphs('<p>'+text+'</p>','A New Song'),[text])

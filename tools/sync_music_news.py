#!/usr/bin/env python3
"""Bounded RSS/Atom music discovery publisher. Standard library only; no APK edits."""
import argparse
import datetime as dt
import email.utils
import hashlib
import html
from html.parser import HTMLParser
import json
import os
from pathlib import Path
import re
import tempfile
import time
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
MAX_BODY = 3 * 1024 * 1024
MAX_CARDS = 200
PER_SOURCE = 35
RETENTION = 30 * 86400
# These are discovery candidates, not a guarantee of availability or editorial coverage.
SOURCES = [
    ('NME Music', 'https://www.nme.com/news/music/feed', 'News'),
    ('Rolling Stone', 'https://www.rollingstone.com/music/music-news/feed/', 'News'),
    ('Pitchfork News', 'https://pitchfork.com/rss/news/', 'News'),
    ('Billboard', 'https://www.billboard.com/feed/', 'News'),
    ('Consequence', 'https://consequence.net/feed/', 'Discovery'),
    ('NME Asia', 'https://www.nme.com/en_asia/feed', 'Asia'),
    ('POP Hari Ini', 'https://pophariini.com/feed/', 'Indonesia'),
    ('NME Reviews', 'https://www.nme.com/reviews/album/feed', 'Reviews'),
    ('Vevo', 'https://www.youtube.com/feeds/videos.xml?channel_id=UC2pmfLm7iq6Ov1UwYrWYkZA', 'Videos'),
    ('ANTARA Hiburan', 'https://www.antaranews.com/rss/hiburan.xml', 'Indonesia'),
    ('Creativeman', 'https://www.creativeman.co.jp/feed/', 'Live News'),
    ('Pollstar', 'https://news.pollstar.com/feed/', 'Live Industry'),
]

def clean(text):
    return re.sub(r'\s+', ' ', html.unescape(re.sub(r'<[^>]+>', ' ', text or ''))).strip()

def safe_url(url):
    try:
        p = urllib.parse.urlsplit((url or '').strip())
        return p.scheme in ('http', 'https') and bool(p.hostname) and not p.username and not p.password
    except ValueError:
        return False

def fetch(url):
    if not safe_url(url):
        raise ValueError('Invalid source URL')
    request = urllib.request.Request(url, headers={'User-Agent': 'VoidTuneNews/1.0 (RSS aggregator)', 'Accept': 'application/rss+xml, application/atom+xml, application/xml, text/xml'})
    with urllib.request.urlopen(request, timeout=15) as response:
        data = response.read(MAX_BODY + 1)
    if len(data) > MAX_BODY:
        raise ValueError('Feed exceeds size budget')
    return data

def timestamp(value):
    if not value:
        return None
    try:
        parsed = email.utils.parsedate_to_datetime(value)
    except (ValueError, TypeError):
        try:
            parsed = dt.datetime.fromisoformat(value.replace('Z', '+00:00'))
        except ValueError:
            return None
    if parsed.tzinfo is None:
        return None
    return int(parsed.timestamp())

def canonical(url):
    p = urllib.parse.urlsplit(url)
    query = [(k, v) for k, v in urllib.parse.parse_qsl(p.query) if not k.lower().startswith('utm_') and k.lower() not in ('fbclid', 'gclid')]
    return urllib.parse.urlunsplit((p.scheme.lower(), p.netloc.lower(), p.path, urllib.parse.urlencode(query), ''))

MIXED_SOURCES = {'Consequence', 'NME Asia', 'ANTARA Hiburan', 'Billboard'}
MUSIC_TERMS = re.compile(r'\b(music|musisi|musik|lagu|single|album|singer|penyanyi|band|rapper|rap|gitar|guitar|konser|concert|festival|tour|tur|gig|jazz|k-pop|kpop|soundtrack|spotify|billboard\s+hot|grammy|vinyl|ep|rilis|merilis)\b', re.I)

def classify(title, default):
    # Editorial hints only: a tour announcement is not a structured event listing.
    if default in ('Videos', 'Reviews'):
        return default
    if re.search(r'\b(konser|concert|festival|tour|tur)\b', title, re.I):
        return 'Live News'
    if re.search(r'\b(rilis|merilis|single|album|ep|release|releases|debut)\b', title, re.I):
        return 'Releases News'
    return default

class FeedParagraphs(HTMLParser):
    """Preserve RSS prose boundaries, excluding embeds and publisher boilerplate."""
    BLOCKS = {'p', 'div', 'section', 'article', 'h2', 'h3', 'li', 'blockquote'}
    SKIP = {'script', 'style', 'iframe', 'figure', 'figcaption', 'nav', 'footer', 'noscript'}

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.parts, self.buffer, self.skipped = [], [], []

    def flush(self):
        value = clean(''.join(self.buffer))
        value = re.sub(r'\s+([,.;:!?])', r'\1', value)
        if value:
            self.parts.append(value)
        self.buffer = []

    def handle_starttag(self, tag, attrs):
        if self.skipped:
            if tag not in {'img', 'br', 'hr', 'meta', 'link', 'input', 'source', 'wbr'}:
                self.skipped.append(tag)
            return
        attr = dict(attrs)
        classes = (attr.get('class', '') + ' ' + attr.get('id', '')).lower()
        if tag in self.SKIP or re.search(r'(?:^|[ _-])(related|newsletter|advertisement|social-share|read-more|byline|post-credit)(?:$|[ _-])', classes):
            self.flush()
            self.skipped.append(tag)
        elif tag in self.BLOCKS or tag == 'br':
            self.flush()
            if tag == 'li':
                self.buffer.append('- ')

    def handle_endtag(self, tag):
        if self.skipped:
            if tag == self.skipped[-1]:
                self.skipped.pop()
            return
        if tag in self.BLOCKS:
            self.flush()

    def handle_data(self, value):
        if not self.skipped:
            self.buffer.append(value)


def article_paragraphs(raw, title):
    parser = FeedParagraphs()
    parser.feed(raw)
    parser.flush()
    results, seen, used = [], set(), 0
    for value in parser.parts:
        # RSS summaries often append linked title + byline, not article prose.
        if title and title.casefold() in value.casefold():
            at = value.casefold().find(title.casefold())
            if at > 50 and re.search(r'[.!?。]\s*$', value[:at]):
                value = value[:at].strip()
        if not value or value.casefold() == title.casefold():
            continue
        if re.search(r'^(the post .* appeared first on|please click the link|read (?:the full|more)|subscribe|sign up|follow us|related[: ]|all rights reserved)', value, re.I):
            continue
        key = value.casefold()
        if key in seen or len(value) < 25:
            continue
        if used + len(value) > 3000:
            # End on a sentence boundary rather than chopping words.
            room = 3000 - used
            sentences = re.split(r'(?<=[.!?])\s+|(?<=。)', value)
            kept = []
            for sentence in sentences:
                if len(' '.join(kept + [sentence])) > room:
                    break
                kept.append(sentence)
            value = ' '.join(kept)
            if len(value) < 50:
                break
        results.append(value)
        seen.add(key)
        used += len(value)
        if len(results) >= 6 or used >= 3000:
            break
    return results

def prose_quality(paragraphs):
    """Heuristic, not a factuality score: reward unique, complete prose."""
    seen, score = set(), 0
    for paragraph in paragraphs:
        key = clean(paragraph).casefold()
        if key in seen:
            continue
        seen.add(key)
        weight = 0.45 if paragraph.rstrip().endswith(('…', '...')) else 1.0
        if re.search(r'(?i)(subscribe|sign up|all rights reserved|click here)', paragraph):
            weight = 0
        score += min(len(paragraph), 900) * weight
    return score


def retain_good_prose(previous, incoming):
    """Only protect same-item modern news prose; never preserve obsolete tour dates.

    New credit and source links win. Substantial newer text wins even if shorter;
    explicit correction/retraction notices always win over length heuristics.
    """
    def sections(text):
        return [p.strip() for p in text.split('\n\n') if p.strip()]
    def prose(parts):
        return [p for p in parts if not p.startswith(('#', '>', '['))]
    old, new = sections(previous), sections(incoming)
    if not any(p.startswith('[Sumber:') for p in old):
        return incoming
    old_prose, new_prose = prose(old), prose(new)
    if re.search(r'\b(correction|corrected|retraction|retracted|koreksi|ralat|ditarik)\b', incoming, re.I):
        return incoming
    old_score, new_score = prose_quality(old_prose), prose_quality(new_prose)
    if old_score >= 600 and new_score < old_score * 0.35:
        prefix = [p for p in new if p.startswith('>')]
        links = [p for p in new if p.startswith('[')]
        return '\n\n'.join(prefix + old_prose + links) + '\n'
    return incoming


def parse_feed(data, source, category, now):
    root = ET.fromstring(data)
    atom = '{http://www.w3.org/2005/Atom}'
    entries = root.findall('./channel/item') + root.findall(atom + 'entry')
    results = []
    for entry in entries[:40]:
        title = clean(entry.findtext('title') or entry.findtext(atom + 'title'))
        tags = ' '.join(clean(e.text or e.get('term', '')) for e in list(entry.findall('category')) + list(entry.findall(atom + 'category')))
        if source in MIXED_SOURCES and not MUSIC_TERMS.search(title + ' ' + tags):
            continue
        item_category = classify(title, category)
        url = entry.findtext('link')
        if not url:
            url = next((e.get('href') for e in entry.findall(atom + 'link') if e.get('rel', 'alternate') == 'alternate'), '')
        date = timestamp(entry.findtext('pubDate') or entry.findtext(atom + 'published') or entry.findtext(atom + 'updated'))
        if not title or not safe_url(url) or date is None or date > now + 300 or date < now - RETENTION:
            continue
        url = canonical(url.strip())
        raw_desc = entry.findtext('description') or entry.findtext(atom + 'summary') or ''
        full = entry.findtext('{http://purl.org/rss/1.0/modules/content/}encoded') or entry.findtext(atom + 'content') or ''
        paragraphs = article_paragraphs(full, title)
        summary = article_paragraphs(raw_desc, title)
        if prose_quality(summary) > prose_quality(paragraphs):
            paragraphs = summary
        desc = (paragraphs[0] if paragraphs else '')[:500]
        images, videos = [], []
        for media in entry.iter():
            local = media.tag.split('}')[-1]
            media_url = media.get('url') or (media.get('href') if media.get('rel') == 'enclosure' else None)
            kind = media.get('type', '')
            if not safe_url(media_url):
                continue
            if kind.startswith('video/'):
                videos.append(media_url)
            elif local == 'thumbnail' or kind.startswith('image/') or (local == 'content' and media.get('medium') == 'image'):
                images.append(media_url)
        for image in re.findall(r'<img[^>]+src=["\']([^"\']+)', raw_desc, flags=re.I):
            image = html.unescape(image)
            if safe_url(image):
                images.append(image)
        item_id = 'news_' + hashlib.sha256(url.encode()).hexdigest()[:20]
        card = {'id': item_id, 'Title': title, 'Description': desc, 'ImageURL': list(dict.fromkeys(images))[:3], 'Important': False, 'Author': source, 'Date': date, 'SourceURL': url, 'Category': item_category, 'MusicRelevant': True}
        # URLs remain article links, never masquerade as playable image thumbnails.
        author = clean(entry.findtext('{http://purl.org/dc/elements/1.1/}creator') or entry.findtext(atom + 'author/' + atom + 'name') or '')
        published = dt.datetime.fromtimestamp(date, dt.timezone.utc).strftime('%d %b %Y')
        credit = ' · '.join(dict.fromkeys(x for x in (source, author, published) if x))
        lines = [f'> {credit}', '']
        for paragraph in paragraphs:
            lines += [paragraph, '']
        lines += [f'[Sumber: {source}]({url})']
        for video in videos[:1]:
            lines += ['', f'[Video dari feed sumber]({video})']
        results.append((card, '\n'.join(lines) + '\n'))
    return results

def event_on_sale(event):
    """Earliest ticket on-sale date (ISO day) from schema.org offers, or ''.

    Offers may be a single Offer object or a list. availabilityStarts is the
    schema.org on-sale timestamp; validFrom is accepted as a fallback.
    Anything unparsable is dropped rather than guessed.
    """
    offers = event.get('offers')
    if isinstance(offers, dict):
        offers = [offers]
    if not isinstance(offers, list):
        return ''
    dates = []
    for offer in offers:
        if not isinstance(offer, dict):
            continue
        for key in ('availabilityStarts', 'validFrom'):
            day = str(offer.get(key, ''))[:10]
            try:
                dt.date.fromisoformat(day)
            except ValueError:
                continue
            dates.append(day)
            break
    return min(dates) if dates else ''

def parse_frontier(data, now, old):
    """Official promoter's public MusicEvent JSON-LD, grouped per tour.

    Event dates are NOT publication dates. Missing publication dates use a labelled
    first-observed timestamp, preserved on subsequent runs.
    """
    document = data.decode('utf-8', errors='replace') if isinstance(data, bytes) else data
    nodes = []
    def walk(value):
        if isinstance(value, list):
            for child in value:
                walk(child)
        elif isinstance(value, dict):
            kind = value.get('@type', [])
            if kind == 'MusicEvent' or (isinstance(kind, list) and 'MusicEvent' in kind):
                nodes.append(value)
            if '@graph' in value:
                walk(value['@graph'])
    for text in re.findall(r'<script[^>]+type=["\']application/ld\+json["\'][^>]*>(.*?)</script>', document, re.S | re.I):
        try:
            walk(json.loads(text))
        except (ValueError, TypeError):
            continue
    grouped = {}
    today = dt.datetime.fromtimestamp(now, dt.timezone.utc).date().isoformat()
    for event in nodes:
        name = clean(event.get('name', ''))
        url = event.get('url', '')
        if not name or not safe_url(url):
            continue
        parts = urllib.parse.urlsplit(url)
        # Upstream currently emits its CMS host. Only this exact known host is mapped.
        if parts.hostname == 'frontiertouringcom.coredna.site':
            url = urllib.parse.urlunsplit(('https', 'www.frontiertouring.com', parts.path, '', ''))
        elif parts.hostname not in ('frontiertouring.com', 'www.frontiertouring.com'):
            continue
        date = str(event.get('startDate', ''))[:10]
        try:
            dt.date.fromisoformat(date)
        except ValueError:
            continue
        if date < today:
            continue
        status = str(event.get('eventStatus', 'Unknown')).rsplit('/', 1)[-1]
        location = event.get('location') or {}
        venue = clean(location.get('name', '')) if isinstance(location, dict) else ''
        group = grouped.setdefault(canonical(url), {'name': name, 'dates': [], 'images': []})
        on_sale = event_on_sale(event)
        # Same date/venue/status arriving via several offers (or repeated
        # nodes) merges into one row keeping the earliest on-sale date.
        merged = next((i for i, r in enumerate(group['dates']) if r[:3] == (date, venue, status)), None)
        if merged is None:
            group['dates'].append((date, venue, status, on_sale))
        else:
            current = group['dates'][merged][3]
            group['dates'][merged] = (date, venue, status, min((d for d in (current, on_sale) if d), default=''))
        image = event.get('image')
        if isinstance(image, str) and safe_url(image):
            group['images'].append(image)
    existing = {c['id']: c for c in old}
    results = []
    for url, group in list(grouped.items())[:25]:
        ident = 'event_' + hashlib.sha256(url.encode()).hexdigest()[:20]
        dates = sorted(group['dates'])
        observed = existing.get(ident, {}).get('Date', now)
        title = group['name']
        description = f"Frontier Touring · {len(dates)} upcoming listed date(s). First listed: {dates[0][0]}. Check the official page for latest status."
        card = {'id': ident, 'Title': title, 'Description': description, 'ImageURL': list(dict.fromkeys(group['images']))[:1], 'Important': False, 'Author': 'Frontier Touring', 'Date': observed, 'DateNote': 'First observed by VoidTune, not announcement date.', 'SourceURL': url, 'Category': 'Upcoming Tours', 'EventDates': [d[0] for d in dates], 'EventItems': [{'Date': d, 'Venue': v, 'Status': s, **({'OnSale': o} if o else {})} for d, v, s, o in dates], 'SourceKind': 'Official promoter'}
        lines = [f'# {title}', '', '> Frontier Touring · official promoter listing', '', 'News date shown in the app is first observed by VoidTune, not the concert date.', '', '## Listed upcoming dates', '']
        lines += [f'- {date} · {venue or "Venue not supplied"} · {status}' + (f' · On sale from {on_sale}' if on_sale else '') for date, venue, status, on_sale in dates[:40]]
        lines += ['', 'Dates and status are copied from structured source data; check the official page before making plans.', '', f'[Official tour details and ticket links]({url})']
        results.append((card, '\n'.join(lines) + '\n'))
    return results

def merge_catalog(old, fresh, successful, now):
    by_id = {}
    for card in old:
        ident = card.get('id', '')
        if not re.fullmatch(r'[A-Za-z0-9_-]+', ident) or ident.startswith('trend_'):
            continue  # Retire synthetic social cards rather than presenting invented observations.
        card = dict(card)
        if card.get('Author') == 'Frontier Touring' and 'Frontier Touring' in successful and ident not in {c['id'] for c in fresh}:
            continue
        if card.get('EventDates') and max(card['EventDates']) < dt.datetime.fromtimestamp(now, dt.timezone.utc).date().isoformat():
            continue
        if card.get('Author') in MIXED_SOURCES and not card.get('MusicRelevant') and not MUSIC_TERMS.search(card.get('Title', '')):
            continue
        if card.get('Important'):
            # One-time migration of old future-dated pins, NOT a claimed release timestamp.
            if card.get('Date', 0) > now:
                card['Date'] = now
                card['DateNote'] = 'Legacy future timestamp normalized; original publication date unknown.'
        elif not card.get('EventDates') and card.get('Author') in successful and card.get('Date', 0) < now - RETENTION:
            continue
        by_id[ident] = card
    for card in fresh:
        by_id[card['id']] = card
    ordered = sorted(by_id.values(), key=lambda c: (bool(c.get('Important')), c.get('Date', 0)), reverse=True)
    selected, urls, titles, counts = [], set(), set(), {}
    for card in ordered:
        title = re.sub(r'[^\w]+', '', card['Title'].casefold())
        url = canonical(card['SourceURL']) if safe_url(card.get('SourceURL')) else None
        author = card['Author']
        if title in titles or (url and url in urls):
            continue
        if not card.get('Important') and counts.get(author, 0) >= PER_SOURCE:
            continue
        titles.add(title)
        if url:
            urls.add(url)
        counts[author] = counts.get(author, 0) + 1
        selected.append(card)
        if len(selected) >= MAX_CARDS:
            break
    return selected

def atomic_write(path, text):
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists() and path.read_text(encoding='utf-8') == text:
        return
    fd, temp = tempfile.mkstemp(dir=path.parent, prefix='.news-')
    try:
        with os.fdopen(fd, 'w', encoding='utf-8') as out:
            out.write(text)
        os.replace(temp, path)
    finally:
        if os.path.exists(temp):
            os.unlink(temp)

def sync(root=ROOT, dry_run=False):
    now = int(time.time())
    news = root / 'news'
    old = json.loads((news / 'metadata.json').read_text(encoding='utf-8'))
    fresh, bodies, successful, report = [], {}, set(), []
    for source, url, category in SOURCES:
        try:
            parsed = parse_feed(fetch(url), source, category, now)
            if not parsed:
                raise ValueError('No valid recent dated entries; preserve prior cards')
            successful.add(source)
            for card, body in parsed:
                fresh.append(card)
                bodies[card['id']] = body
            report.append({'source': source, 'status': 'ok', 'cards': len(parsed)})
        except Exception as error:
            report.append({'source': source, 'status': 'failed', 'error': str(error)[:250]})
    try:
        parsed = parse_frontier(fetch('https://www.frontiertouring.com/'), now, old)
        if not parsed:
            raise ValueError('No usable upcoming MusicEvent data')
        successful.add('Frontier Touring')
        for card, body in parsed:
            fresh.append(card)
            bodies[card['id']] = body
        report.append({'source': 'Frontier Touring', 'status': 'ok', 'cards': len(parsed), 'kind': 'Official promoter'})
    except Exception as error:
        report.append({'source': 'Frontier Touring', 'status': 'failed', 'error': str(error)[:250]})
    catalog = merge_catalog(old, fresh, successful, now)
    # Never publish metadata pointing at missing content.
    catalog = [c for c in catalog if c['id'] in bodies or (news / 'content' / c['id']).is_file()]
    print(json.dumps({'dry_run': dry_run, 'cards': len(catalog), 'sources': report}, ensure_ascii=False, indent=2))
    if not successful:
        raise RuntimeError('All sources failed; nothing published')
    if not dry_run:
        for card in catalog:
            if card['id'] in bodies:
                path = news / 'content' / card['id']
                incoming = bodies[card['id']]
                if card['id'].startswith('news_') and path.is_file():
                    incoming = retain_good_prose(path.read_text(encoding='utf-8'), incoming)
                atomic_write(path, incoming)
        atomic_write(news / 'metadata.json', json.dumps(catalog, ensure_ascii=False, indent=2) + '\n')
        # Old content is deliberately retained: an APK may still have an older catalog cached.
    return catalog

if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--dry-run', action='store_true')
    args = parser.parse_args()
    sync(dry_run=args.dry_run)

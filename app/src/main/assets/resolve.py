"""Metadata only. Android owns transfers and runs the local media converter."""
import sys, ipaddress, socket, urllib.parse, urllib.request, json, os

archive, js, link = sys.argv[1:4]
playlist = sys.argv[4:] == ["playlist"]
sys.path.insert(0, archive)

def check(url):
    u = urllib.parse.urlsplit(url)
    if u.scheme != 'https' or u.port not in (None, 443) or u.username is not None or not u.hostname:
        raise ValueError('Public HTTPS only')

def guard(event, args):
    if event == 'socket.connect':
        address = args[1]
        if not isinstance(address, tuple) or address[1] != 443:
            raise PermissionError()
        ip = ipaddress.ip_address(address[0])
        if not ip.is_global or ip.is_multicast or ip.version != 4:
            raise PermissionError()
    elif event == 'subprocess.Popen' and args[0] != js:
        raise PermissionError()

sys.addaudithook(guard)
check(link)
import yt_dlp

class SafeDL(yt_dlp.YoutubeDL):
    def urlopen(self, req):
        check(req if isinstance(req, str) else req.url)
        return super().urlopen(req)

redirect = urllib.request.HTTPRedirectHandler.redirect_request
def safe_redirect(self, req, fp, code, msg, headers, url):
    check(url)
    return redirect(self, req, fp, code, msg, headers, url)
urllib.request.HTTPRedirectHandler.redirect_request = safe_redirect

opts = dict(quiet=True, no_warnings=True, cachedir=False, noplaylist=True,
            playlistend=1, socket_timeout=15, proxy='', source_address='0.0.0.0',
            js_runtimes={'quickjs': {'path': js}}, remote_components=set(),
            skip_download=True, simulate=True, ignore_no_formats_error=True)
if playlist:
    opts.update(noplaylist=False, playlistend=50, extract_flat="in_playlist", lazy_playlist=True)
with SafeDL(opts) as dl:
    info = dl.extract_info(link, download=False)
    if playlist:
        from itertools import islice
        rows = []
        for entry in islice(info.get('entries') or (), 50):
            if not entry or entry.get('is_live') or entry.get('has_drm') or entry.get('availability') in ('private','premium_only','subscriber_only','needs_auth'):
                continue
            url = entry.get('webpage_url') or entry.get('url') or ''
            try:
                check(url)
            except ValueError:
                continue
            if len(url) <= 8192:
                rows.append([url, str(entry.get('title') or 'Media')[:160]])
        print(json.dumps(dict(entries=rows)))
        sys.exit(0)
    if info.get('entries') is not None:
        info = next(iter(info['entries']))
    if info.get('is_live') or info.get('availability') in ('private','premium_only','subscriber_only','needs_auth'):
        raise ValueError('Restricted or live')
    formats = []
    for f in info.get('formats') or [info]:
        if f.get('has_drm') or f.get('protocol') != 'https' or f.get('fragments'):
            continue
        row = {k:f.get(k) for k in ('url','height','ext','vcodec','acodec','filesize','filesize_approx','http_headers')}
        formats.append(row)
    print(json.dumps(dict(title=info.get('title'), thumbnail=info.get('thumbnail'),
                          duration=info.get('duration'), formats=formats)))

"""Offline integration test against the APK's actual extractor archive."""
import io, os, sys, json, contextlib, pathlib, runpy, socket
root=pathlib.Path(__file__).resolve().parents[1]/"app/src/main"
archive=str(root/"res/raw/ytdlp")
sys.path.insert(0,archive)
import yt_dlp
from yt_dlp.networking import Response
def mock(self, req, **kwargs):
    return Response(io.BytesIO(b'\x00\x00\x00\x20ftypisom'+b'\0'*4096),
                    'https://example.org/clip.mp4',{'Content-Type':'video/mp4'})
yt_dlp.networking.RequestDirector.send=mock
sys.argv=['-c',archive,'/unused/js','https://example.org/clip.mp4']
output=io.StringIO()
with contextlib.redirect_stdout(output):
    scope=runpy.run_path(str(root/'assets/resolve.py'))
result=json.loads(output.getvalue().strip().splitlines()[-1])
assert result['formats'][0]['url']==sys.argv[-1],result
for address in ['127.0.0.1','169.254.169.254','10.1.1.1','192.168.1.3','224.0.0.1','::1']:
    try: scope['guard']('socket.connect',(None,(address,443)))
    except PermissionError: continue
    raise AssertionError(address)
for url in ['http://example.org','https://test:pw@example.org','https://example.org:22']:
    try: scope['check'](url)
    except ValueError: continue
    raise AssertionError(url)
print('PASS: mock HTTPS media extraction, scheme, credentials, port and IP checks')

def playlist_mock(self, url, download=False, **kwargs):
    assert not download and self.params["playlistend"]==50 and self.params["extract_flat"]=="in_playlist"
    return {"entries":[{"title":"one","url":"https://example.org/one"},
                       {"url":"http://example.org/unsafe"},
                       {"url":"https://example.org/private","availability":"private"},
                       {"url":"https://example.org/stream","is_live":True},
                       {"url":"https://example.org/restricted","has_drm":True}] +
                      [{"url":"https://example.org/"+str(i)} for i in range(90)]}
yt_dlp.YoutubeDL.extract_info=playlist_mock
sys.argv.append("playlist")
output=io.StringIO()
with contextlib.redirect_stdout(output):
    try: runpy.run_path(str(root/'assets/resolve.py'))
    except SystemExit as end: assert end.code==0
entries=json.loads(output.getvalue().strip().splitlines()[-1])['entries']
assert len(entries)==46 and entries[0]==['https://example.org/one','one'] and entries[-1][0].endswith('/44')
print('PASS: public playlist selection, restricted entry filtering and cap')

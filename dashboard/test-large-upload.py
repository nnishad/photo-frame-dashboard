"""Real >4 GiB transport regression against an explicitly selected local ADB forward.
Synthetic PNG payload tests transfer/storage integrity, not video codec playback.
Run: python -u dashboard/test-large-upload.py [bytes] [port]
"""
import concurrent.futures
import hashlib
import http.client
import json
import os
import socket
import sys
import threading
import time
import base64

SIZE = int(sys.argv[1]) if len(sys.argv) > 1 else 5 * 1024**3
PORT = int(sys.argv[2]) if len(sys.argv) > 2 else 18766
HOST = '127.0.0.1'
stop = threading.Event()
latencies = []
health_errors = []

def request(method, path, body=None):
    conn = http.client.HTTPConnection(HOST, PORT, timeout=120)
    try:
        conn.request(method, path, body)
        response = conn.getresponse()
        data = response.read()
        if response.status != 200:
            raise RuntimeError((response.status, data[:512]))
        return data
    finally:
        conn.close()

def monitor():
    while not stop.wait(5):
        start = time.monotonic()
        try:
            request('GET', '/api/status')
            latencies.append(time.monotonic() - start)
        except Exception as error:
            health_errors.append(str(error))

item = None
thread = threading.Thread(target=monitor, daemon=True)
status = json.loads(request('GET', '/api/status'))
assert status['freeMB'] * 1024**2 > SIZE + 32 * 1024**2, status
print('START:', SIZE, 'bytes; free storage:', status['freeMB'], 'MiB', flush=True)
# Valid tiny image with padding avoids invoking a video decoder on synthetic data.
prefix = base64.b64decode('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aX1sAAAAASUVORK5CYII=')
block = os.urandom(1024 * 1024)
expected = hashlib.sha256()
thread.start()
start = time.monotonic()
last_report = start
try:
    conn = http.client.HTTPConnection(HOST, PORT, timeout=120)
    conn.putrequest('POST', '/api/upload?name=large-transfer-regression.png&type=image')
    conn.putheader('Content-Length', str(SIZE))
    conn.endheaders()
    conn.send(prefix)
    expected.update(prefix)
    sent = len(prefix)
    while sent < SIZE:
        part = block[:min(len(block), SIZE - sent)]
        conn.send(part)
        expected.update(part)
        sent += len(part)
        now = time.monotonic()
        if now - last_report >= 30:
            print('UPLOAD: %.1f%%; %.1f MiB/s; elapsed %.0fs' % (sent / SIZE * 100, sent / 1024**2 / (now - start), now - start), flush=True)
            last_report = now
    response = conn.getresponse()
    data = response.read()
    assert response.status == 200, (response.status, data)
    item = json.loads(data)
    conn.close()
    assert item['sizeBytes'] == SIZE, item
    upload_seconds = time.monotonic() - start
    print('UPLOAD COMPLETE: %.2fs; %d bytes stored' % (upload_seconds, item['sizeBytes']), flush=True)
    conn = http.client.HTTPConnection(HOST, PORT, timeout=120)
    conn.request('GET', '/media/' + item['filename'])
    response = conn.getresponse()
    assert response.status == 200
    assert int(response.getheader('Content-Length')) == SIZE
    actual = hashlib.sha256()
    received = 0
    download_start = last_report = time.monotonic()
    while True:
        part = response.read(1024 * 1024)
        if not part:
            break
        actual.update(part)
        received += len(part)
        now = time.monotonic()
        if now - last_report >= 30:
            print('VERIFY: %.1f%%; %.1f MiB/s; elapsed %.0fs' % (received / SIZE * 100, received / 1024**2 / (now - download_start), now - download_start), flush=True)
            last_report = now
    conn.close()
    assert received == SIZE
    assert actual.digest() == expected.digest(), 'SHA256 MISMATCH'
    # Exercise 64-bit seeking above the 4 GiB boundary as video playback does.
    conn = http.client.HTTPConnection(HOST, PORT, timeout=120)
    offset = min(4 * 1024**3 + 12345, SIZE - 1024)
    conn.request('GET', '/media/' + item['filename'], headers={'Range': 'bytes=%d-%d' % (offset, offset + 1023)})
    response = conn.getresponse()
    assert response.status == 206
    tail = response.read()
    assert len(tail) == 1024
    block_offset = (offset - len(prefix)) % len(block)
    assert tail == (block + block)[block_offset:block_offset + 1024]
    conn.close()
    result = {'bytes': SIZE, 'sha256': actual.hexdigest(), 'uploadSeconds': round(upload_seconds, 2), 'downloadSeconds': round(time.monotonic() - download_start, 2), 'statusRequests': len(latencies), 'maxStatusLatencySeconds': round(max(latencies, default=0), 3), 'statusErrors': health_errors, 'rangeAbove4GiB': True}
    print('PASS:', json.dumps(result), flush=True)
finally:
    stop.set()
    thread.join(timeout=1)
    if item:
        request('POST', '/api/media/update', json.dumps({'action': 'delete', 'id': item['id']}))
        assert not any(entry['id'] == item['id'] for entry in json.loads(request('GET', '/api/media')))
        print('CLEANUP: removed test media', flush=True)

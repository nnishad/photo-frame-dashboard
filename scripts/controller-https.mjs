import https from 'node:https';
import http from 'node:http';
import fs from 'node:fs';
// Certificate must be trusted by each sender. Keep keys outside the repository.
const [cert, key, upstream = 'http://192.168.68.55:8766', port = '8443'] = process.argv.slice(2);
if (!cert || !key) throw Error('Usage: node scripts/controller-https.mjs cert.pem key.pem [frame-url] [port]');
const target = new URL(upstream);
function diagnostic(event, details) {
  console.log(JSON.stringify({ time: new Date().toISOString(), event, ...details }));
}
const server = https.createServer({ cert: fs.readFileSync(cert), key: fs.readFileSync(key) }, (request, response) => {
  diagnostic('request', { peer: request.socket.remoteAddress, method: request.method });
  const headers = { ...request.headers, host: target.host };
  delete headers['transfer-encoding'];
  const relay = http.request(new URL(new URL(request.url, 'https://controller.invalid').pathname + new URL(request.url, 'https://controller.invalid').search, target), { method: request.method, headers }, incoming => {
    response.writeHead(incoming.statusCode, incoming.headers);
    incoming.pipe(response);
  });
  relay.on('error', error => {
    diagnostic('upstream-error', { code: error.code });
    if (!response.headersSent) response.writeHead(502);
    response.end();
  });
  request.on('aborted', () => relay.destroy());
  response.on('close', () => relay.destroy());
  request.pipe(relay);
});
server.on('connection', socket => diagnostic('tcp-connection', { peer: socket.remoteAddress }));
server.on('secureConnection', socket => diagnostic('tls-connected', { peer: socket.remoteAddress, protocol: socket.getProtocol() }));
server.on('tlsClientError', (error, socket) => diagnostic('tls-error', { peer: socket.remoteAddress, code: error.code, message: error.message }));
server.listen(Number(port), '0.0.0.0', () => console.log(`Controller HTTPS listening on port ${port}`));

// A fake Roomba for development: node tools/fake-robot.mjs [port] [cipher]
// BLID "fake", password "secret". Needs openssl for the certificate.
import { execFileSync } from 'node:child_process';
import dgram from 'node:dgram';
import { mkdtempSync, readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import tls from 'node:tls';

const port = Number(process.argv[2] || 8883);
const ciphers = process.argv[3];
const dir = mkdtempSync(path.join(tmpdir(), 'robot-'));
const [key, cert] = ['key.pem', 'cert.pem'].map((file) => path.join(dir, file));
execFileSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '30',
  '-subj', '/CN=Roomba-fake', '-keyout', key, '-out', cert], { stdio: 'ignore' });

const reported = {
  name: 'Fake Roomba',
  batPct: 88,
  bin: { present: true, full: false },
  cleanMissionStatus: { cycle: 'none', phase: 'charge', error: 0, notReady: 0, mssnM: 0 },
  lastCommand: {
    command: 'start', initiator: 'rmtApp', ordered: 1, pmap_id: 'MAP', user_pmapv_id: 'OLD',
    regions: [{ region_id: '5', region_name: 'Hallway', type: 'rid' }]
  },
  pmaps: [{ MAP: 'NEW' }],
  cap: { multiPass: 2, edge: 0, binFullDetect: 2 },
  noAutoPasses: false, twoPass: false, openOnly: false, binPause: true, evacAllowed: true
};
const phases = {
  start: ['clean', 'run'], resume: ['clean', 'run'], pause: ['clean', 'stop'],
  stop: ['none', 'stop'], dock: ['none', 'hmUsrDock'],
  evac: ['none', 'evac']
};

const text = (value) => {
  const bytes = Buffer.from(value);
  return Buffer.concat([Buffer.from([bytes.length >> 8, bytes.length & 255]), bytes]);
};
const packet = (header, body) => {
  const length = [];
  let left = body.length;
  do {
    length.push((left & 127) | (left > 127 ? 128 : 0));
    left >>= 7;
  } while (left);
  return Buffer.concat([Buffer.from([header, ...length]), body]);
};

tls.createServer({
  key: readFileSync(key), cert: readFileSync(cert),
  ...(ciphers ? { ciphers, maxVersion: 'TLSv1.2' } : {})
}, (socket) => {
  console.log('connected', socket.getProtocol(), socket.getCipher().standardName);
  let buffer = Buffer.alloc(0);
  const report = (state) => socket.write(packet(0x32, Buffer.concat([
    text('$aws/things/fake/shadow/update'), Buffer.from([0, 1]),
    Buffer.from(JSON.stringify({ state: { reported: state } }))
  ])));

  socket.on('error', () => {});
  socket.on('close', () => console.log('disconnected'));
  socket.on('data', (data) => {
    buffer = Buffer.concat([buffer, data]);
    for (;;) {
      let length = 0;
      let at = 1;
      let byte;
      do {
        if (at >= buffer.length) return;
        byte = buffer[at];
        length += (byte & 127) << (7 * (at - 1));
        at += 1;
      } while (byte & 128);
      if (buffer.length < at + length) return;
      const type = buffer[0] >> 4;
      const body = buffer.subarray(at, at + length);
      buffer = buffer.subarray(at + length);

      if (type === 1) {
        const ok = body.includes(text('secret'));
        socket.write(Buffer.from([0x20, 2, 0, ok ? 0 : 5]));
        if (!ok) return socket.end();
        const { name, batPct, ...rest } = reported;
        report({ name, batPct });
        report(rest);
      } else if (type === 3) {
        const topicEnd = 2 + body.readUInt16BE(0);
        const topic = body.toString('utf8', 2, topicEnd);
        const command = JSON.parse(body.subarray(topicEnd));
        console.log(topic, JSON.stringify(command));
        if (topic === 'delta') {
          Object.assign(reported, command.state);
          report(command.state);
          continue;
        }
        const next = phases[command.command];
        if (next) {
          const [cycle, phase] = next;
          reported.cleanMissionStatus = { ...reported.cleanMissionStatus, cycle, phase };
          report({ cleanMissionStatus: reported.cleanMissionStatus });
        }
      } else if (type === 12) {
        socket.write(Buffer.from([0xd0, 0]));
      } else if (type === 14) {
        socket.end();
      } else if (type === 15) {
        socket.write(packet(0xf0, Buffer.concat([Buffer.from('efcc3b2900', 'hex'), Buffer.from('secret')])));
      }
    }
  });
}).listen(port, () => console.log(`fake robot on ${port}`));

// Answers the Wi-Fi search. Set DISCOVERY_IP to the address to announce.
const { DISCOVERY_IP: ip, DISCOVERY_BIND: bind } = process.env;
if (ip) {
  const udp = dgram.createSocket({ type: 'udp4', reuseAddr: true });
  udp.on('message', (message, from) => {
    if (message.toString() !== 'irobotmcs') return;
    udp.send(JSON.stringify({ hostname: 'iRobot-fake', robotname: 'Fake Roomba', ip }), from.port, from.address);
  });
  udp.bind(5678, bind);
}

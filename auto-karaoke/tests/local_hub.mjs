// The real Worker code on an in-memory SQLite, listening on 127.0.0.1. Prints its port.
import { createServer } from 'node:http';
import { handleRequest } from '../../lrc-hub/src/index.ts';
import { SqliteD1 } from '../../lrc-hub/test/helpers/d1-sqlite.ts';

const env = { DB: new SqliteD1() };
const server = createServer(async (req, res) => {
    const chunks = [];
    for await (const chunk of req) chunks.push(chunk);
    const body = req.method === 'GET' ? undefined : Buffer.concat(chunks);
    const reply = await handleRequest(new Request(`http://127.0.0.1${req.url}`, { method: req.method, headers: req.headers, body }), env);
    res.writeHead(reply.status, Object.fromEntries(reply.headers));
    res.end(await reply.text());
});
server.listen(0, '127.0.0.1', () => console.log(server.address().port));

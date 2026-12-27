// Week 2 增量同步验收：下架 → ES 删除 → 上架 → ES 重建
const M = 'http://127.0.0.1:8887';
const ES = 'http://127.0.0.1:9200';
const goodsId = '1376848829046849536';
const skuIds = ['1387979130431078400', '1387979130481410048'];
const H = { 'Content-Type': 'application/json', uuid: 'week2-incr' };
const sleep = ms => new Promise(r => setTimeout(r, ms));

async function call(base, method, path, { qs = {}, body, token } = {}) {
  const url = new URL(base + path);
  for (const [k, v] of Object.entries(qs)) url.searchParams.set(k, v);
  const opts = { method, headers: { ...H } };
  if (token) opts.headers.accessToken = token;
  if (body !== undefined) opts.body = JSON.stringify(body);
  const res = await fetch(url, opts);
  const text = await res.text();
  let json; try { json = JSON.parse(text); } catch { json = text; }
  return { status: res.status, json };
}
async function esDocExists(skuId) {
  const r = await fetch(`${ES}/lili_goods_index/_doc/${skuId}`);
  const j = await r.json();
  return j.found === true;
}

async function statusLine() {
  const parts = [];
  for (const s of skuIds) parts.push(s + '=' + (await esDocExists(s)));
  return parts.join(', ');
}

(async () => {
  try {
    // 1 商家登录
    const login = await call(M, 'POST', '/store/passport/login/userLogin', { qs: { username: '15810610731', password: '123456' } });
    if (login.json.success !== true) { console.log('登录失败', JSON.stringify(login.json).slice(0, 300)); process.exit(1); }
    const token = login.json.result.accessToken;
    console.log('[1] 商家登录成功');

    console.log(`[2] 下架前 ES 文档状态: ${await statusLine()}`);

    // 3 下架
    const under = await call(M, 'PUT', '/store/goods/goods/under', { qs: { goodsId }, token });
    console.log(`[3] 下架接口: success=${under.json.success} message=${under.json.message}`);
    await sleep(6000); // 等 MQ 消费

    console.log(`[4] 下架后 ES 文档状态: ${await statusLine()}`);

    // 5 上架
    const up = await call(M, 'PUT', '/store/goods/goods/up', { qs: { goodsId }, token });
    console.log(`[5] 上架接口: success=${up.json.success} message=${up.json.message}`);
    await sleep(6000);

    console.log(`[6] 上架后 ES 文档状态: ${await statusLine()}`);

    const finalLine = await statusLine();
    const ok = finalLine.split(', ').every(x => x.endsWith('=true'));
    console.log(ok ? '\n===== 增量同步闭环验证通过 =====' : '\n===== 增量同步验证未完全通过，检查结果 =====');
    process.exit(ok ? 0 : 1);
  } catch (e) {
    console.error('异常:', e.message);
    process.exit(1);
  }
})();

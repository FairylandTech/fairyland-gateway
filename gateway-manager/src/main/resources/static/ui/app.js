// 管理页面。只调用公开的管理 API,没有自己的后端接口。
// 来自接口的内容都用文本节点显示,不拼接 HTML。

const KEY = 'gateway-key'; // 保存在 sessionStorage,关闭标签页后失效
const $ = id => document.getElementById(id);
const main = $('main'), bar = $('bar'), dialog = $('dialog'), toast = $('toast');

let me = null;
let visit = 0; // 每次切换页面加一,忽略上一个页面迟到的结果

// ---------- 元素 ----------

function h(tag, props, ...children) {
    const el = document.createElement(tag);
    for (const [name, value] of Object.entries(props ?? {})) {
        if (name.startsWith('on')) el.addEventListener(name.slice(2), value);
        else if (name in el) el[name] = value;
        else if (value !== undefined && value !== null) el.setAttribute(name, value);
    }
    el.append(...children.flat().filter(child => child !== null && child !== undefined && child !== false));
    return el;
}

const button = (text, onclick, className = '') => h('button', {type: 'button', className, onclick: guard(onclick)}, text);
const field = (text, input, hint, className = '') => h('label', {className: 'field ' + className},
    h('span', null, text), input, hint && h('small', {className: 'muted'}, hint));
const check = (text, input) => h('label', {className: 'check'}, input, text);
const panel = (title, ...children) => h('section', {className: 'panel'}, title && h('h2', null, title), ...children);
const head = (title, ...actions) => h('div', {className: 'head'}, h('h1', null, title), h('div', {className: 'row'}, actions));
const state = (text, tone) => h('span', {className: 'state ' + tone}, text);
const time = value => value ? new Date(value).toLocaleString('zh-CN', {hour12: false}) : '—';
const lines = text => text.split(/[\n,]/).map(line => line.trim()).filter(Boolean);
const number = input => input.value === '' ? undefined : Number(input.value);

function size(bytes) {
    if (bytes < 1024) return bytes + ' B';
    return bytes < 1024 * 1024 ? (bytes / 1024).toFixed(1) + ' KB' : (bytes / 1024 / 1024).toFixed(1) + ' MB';
}

/** 只刷新一个面板,不影响同一页里没有保存的修改。build 用来重新生成这个面板。 */
function refreshable(build) {
    let el;
    const refresh = async () => {
        const next = await build(refresh);
        el?.replaceWith(next);
        return el = next;
    };
    return refresh();
}

/** columns 是 [标题, 单元格内容的函数, 样式类]。 */
function table(rows, empty, ...columns) {
    if (!rows.length) return h('p', {className: 'muted'}, empty);
    return h('div', {className: 'scroll'}, h('table', null,
        h('thead', null, h('tr', null, columns.map(([title]) => h('th', {scope: 'col'}, title)))),
        h('tbody', null, rows.map(row => h('tr', null,
            columns.map(([, cell, className = '']) => h('td', {className}, cell(row))))))));
}

// ---------- 提示 ----------

let toastTimer;

function say(text) {
    clearTimeout(toastTimer);
    toast.textContent = text;
    toast.hidePopover(); // 重新显示,才会排在对话框上面
    toast.showPopover();
    toastTimer = setTimeout(() => toast.hidePopover(), 6000);
}

/** 执行期间禁用按钮,出错时显示原因。 */
function guard(action) {
    return async event => {
        event.preventDefault();
        const el = event.submitter ?? event.currentTarget;
        el.disabled = true;
        try {
            await action(event);
        } catch (error) {
            say(error.message);
        } finally {
            el.disabled = false;
        }
    };
}

function open(...children) {
    dialog.replaceChildren(h('div', {className: 'stack'}, children));
    if (!dialog.open) dialog.showModal();
}

/** 确认后执行 action,失败时保留对话框。 */
function confirmThen(title, text, label, action) {
    open(h('h2', null, title), h('p', null, text), h('div', {className: 'buttons'},
        button('取消', () => dialog.close()),
        button(label, async () => {
            await action();
            dialog.close();
        }, 'danger')));
}

/** 完整的密钥只显示这一次。 */
function showKey(name, key, usage) {
    open(h('h2', null, `密钥“${name}”已创建`),
        h('p', null, '完整的密钥只显示这一次,请现在保存。'),
        h('code', {className: 'secret'}, key),
        usage && h('p', {className: 'muted small'}, usage),
        h('div', {className: 'buttons'},
            button('复制', async () => {
                try {
                    await navigator.clipboard.writeText(key);
                } catch {
                    throw new Error('浏览器不允许复制,请手动选择密钥');
                }
                say('已复制');
            }),
            button('我已保存', () => dialog.close(), 'primary')));
}

// ---------- 接口 ----------

async function api(method, path, body) {
    const file = body instanceof Blob;
    const headers = {Authorization: 'Bearer ' + sessionStorage.getItem(KEY)};
    if (body !== undefined) headers['Content-Type'] = file ? 'application/zip' : 'application/json';
    let response;
    try {
        response = await fetch('/api/v1' + path,
            {method, headers, body: body === undefined || file ? body : JSON.stringify(body)});
    } catch {
        throw new Error('无法连接网关,请检查网络');
    }
    if (response.status === 204) return null;
    const result = await response.json().catch(() => ({}));
    if (response.ok) return result.data;
    if (response.status === 401 && me) logout();
    throw new Error(result.message ?? `请求失败,状态码 ${response.status}`);
}

// ---------- 登录 ----------

function logout() {
    sessionStorage.removeItem(KEY);
    me = null;
    if (dialog.open) dialog.close();
    render();
}

function loginPage() {
    const input = h('input', {type: 'password', required: true, autocomplete: 'off'});
    main.replaceChildren(h('form', {
        className: 'panel login', onsubmit: guard(async () => {
            const key = input.value.trim();
            if (!/^[\x21-\x7e]+$/.test(key)) throw new Error('API Key 的格式不正确');
            sessionStorage.setItem(KEY, key);
            try {
                me = await api('GET', '/me');
            } catch (error) {
                sessionStorage.removeItem(KEY);
                throw error;
            }
            await render();
        })
    }, h('h1', null, '网关管理'), field('API Key', input, '关闭标签页后需要重新输入'),
        h('button', {className: 'primary'}, '登录')));
    input.focus();
}

// ---------- 站点 ----------

const CERTIFICATE = {PENDING: ['等待签发', 'warn'], ACTIVE: ['有效', 'good'], FAILED: ['签发失败', 'bad'], EXPIRED: ['已过期', 'bad']};

function protection(site) {
    const items = [];
    if (site.ipAllow.length) items.push('IP 白名单');
    if (site.ipDeny.length) items.push('IP 黑名单');
    if (site.rules.some(rule => rule.requireKey)) items.push('密钥鉴权');
    if (site.rules.some(rule => rule.rateLimit)) items.push('限流');
    return items.join('、') || '—';
}

async function sitesPage() {
    const sites = await api('GET', '/sites');
    return [head('站点', button('新建站点', () => location.hash = '#/sites/new', 'primary')),
        panel(null, table(sites, '还没有站点。新建站点并绑定域名后,就可以转发请求或发布网页。',
            ['名称', site => h('a', {href: '#/sites/' + site.id}, site.name)],
            ['域名', site => [...site.domains.slice(0, 5).map(domain => h('div', {className: 'mono'}, domain)),
                site.domains.length > 5 && h('div', {className: 'muted'}, `等 ${site.domains.length} 个`)]],
            ['访问控制', protection],
            me.role === 'ADMIN' ? ['所有者', site => site.owner] : ['规则', site => `${site.rules.length} 条`],
            ['更新时间', site => time(site.updatedAt), 'time']))];
}

function ruleEditor(rule, upstreams, remove) {
    const path = h('input', {value: rule.path, required: true, className: 'mono'});
    const type = h('select', null, h('option', {value: 'PROXY'}, '转发到后端'), h('option', {value: 'STATIC'}, '静态文件'));
    type.value = rule.type;
    const upstream = h('select', null, upstreams.map(({name}) => h('option', {value: name}, name)));
    if (rule.upstream) upstream.value = rule.upstream;
    const websocket = h('input', {type: 'checkbox', checked: !!rule.websocket});
    const spaFallback = h('input', {type: 'checkbox', checked: !!rule.spaFallback});
    const requireKey = h('input', {type: 'checkbox', checked: !!rule.requireKey});
    const limits = Object.fromEntries(['second', 'minute', 'hour'].map(period =>
        [period, h('input', {type: 'number', min: 1, step: 1, max: 2147483647, value: rule.rateLimit?.[period] ?? ''})]));
    const limitHint = h('small', {className: 'muted'});
    const readTimeout = h('input', {type: 'number', min: 1, max: 3600, step: 1, value: rule.readTimeout ?? ''});
    const proxyOnly = [field('后端', upstream, null, 'grow')];
    const proxyTimeout = field('读超时(秒)', readTimeout,
        '等待后端返回数据的最长时间。留空时为 60 秒,支持 WebSocket 时为 3600 秒。填写后,请求失败时不会自动重试');
    const proxyChecks = h('div', {className: 'row center'}, check('支持 WebSocket', websocket), check('访问时需要密钥', requireKey));
    const staticChecks = h('div', {className: 'row center'}, check('找不到文件时返回首页(单页应用)', spaFallback));
    const refresh = () => {
        const proxy = type.value === 'PROXY';
        proxyOnly[0].hidden = proxyChecks.hidden = proxyTimeout.hidden = !proxy;
        readTimeout.disabled = !proxy; // 隐藏的输入框不参与校验
        staticChecks.hidden = proxy;
        upstream.required = proxy;
        limitHint.textContent = (proxy && requireKey.checked ? '每个密钥单独计数' : '每个访客 IP 单独计数') + ',留空表示不限制';
    };
    type.addEventListener('change', refresh);
    requireKey.addEventListener('change', refresh);
    refresh();
    const el = h('fieldset', null, h('legend', null, '规则'),
        h('div', {className: 'row'}, field('路径', path, null, 'grow'), field('类型', type, null, 'grow'), proxyOnly,
            button('删除', () => remove(el), 'danger')),
        proxyChecks, proxyTimeout, staticChecks,
        h('div', {className: 'stack'}, h('div', {className: 'row'},
            field('每秒最多请求', limits.second, null, 'narrow'), field('每分钟最多请求', limits.minute, null, 'narrow'),
            field('每小时最多请求', limits.hour, null, 'narrow')), limitHint));
    el.read = () => {
        const rateLimit = {second: number(limits.second), minute: number(limits.minute), hour: number(limits.hour)};
        return {
            path: path.value.trim(), type: type.value,
            ...(type.value === 'PROXY'
                ? {upstream: upstream.value, websocket: websocket.checked, requireKey: requireKey.checked, readTimeout: number(readTimeout)}
                : {spaFallback: spaFallback.checked}),
            rateLimit: Object.values(rateLimit).some(value => value !== undefined) ? rateLimit : undefined
        };
    };
    return el;
}

function siteForm(site, upstreams, save) {
    const name = h('input', {value: site.name, required: true, maxLength: 100});
    const owner = h('input', {value: site.owner ?? me.name, required: true});
    const domains = h('textarea', {value: site.domains.join('\n'), required: true, rows: 3});
    const forceHttps = h('input', {type: 'checkbox', checked: site.forceHttps});
    const ipAllow = h('textarea', {value: site.ipAllow.join('\n'), rows: 3});
    const ipDeny = h('textarea', {value: site.ipDeny.join('\n'), rows: 3});
    const rules = h('div', {className: 'stack'});
    const remove = el => {
        if (rules.children.length === 1) throw new Error('站点至少要有一条规则');
        el.remove();
    };
    const add = rule => rules.append(ruleEditor(rule, upstreams, remove));
    site.rules.forEach(add);
    return h('form', {
        className: 'panel', onsubmit: guard(() => save({
            name: name.value.trim(), domains: lines(domains.value), forceHttps: forceHttps.checked,
            ipAllow: lines(ipAllow.value), ipDeny: lines(ipDeny.value),
            owner: me.role === 'ADMIN' ? owner.value.trim() : undefined,
            rules: [...rules.children].map(el => el.read())
        }))
    },
        h('div', {className: 'columns'}, field('名称', name), me.role === 'ADMIN' && field('所有者', owner, '填写用户名')),
        field('域名', domains, '每行一个'),
        check('有证书后,把 HTTP 跳转到 HTTPS', forceHttps),
        h('h2', null, '转发规则'), rules,
        h('div', null, button('添加规则', () => add({path: '/', type: upstreams.length ? 'PROXY' : 'STATIC'}))),
        h('h2', null, 'IP 黑白名单'),
        h('div', {className: 'columns'},
            field('白名单', ipAllow, '每行一个 IP 或网段。填写后,只有名单里的 IP 可以访问'),
            field('黑名单', ipDeny, '每行一个 IP 或网段。同时在白名单里时,仍然不能访问')),
        h('div', {className: 'buttons'}, h('button', {className: 'primary'}, '保存')));
}

async function newSitePage() {
    const upstreams = await api('GET', '/upstreams');
    const draft = {
        name: '', domains: [], forceHttps: true, ipAllow: [], ipDeny: [],
        rules: [{path: '/', type: upstreams.length ? 'PROXY' : 'STATIC'}]
    };
    return [head('新建站点'),
        !upstreams.length && h('p', {className: 'note'}, '还没有登记后端,目前只能使用静态文件。后端由管理员登记。'),
        siteForm(draft, upstreams, async body => {
            const site = await api('POST', '/sites', body);
            say('站点已创建');
            location.hash = '#/sites/' + site.id;
        })];
}

async function sitePage(id) {
    const base = '/sites/' + id;
    const [site, upstreams] = await Promise.all([api('GET', base), api('GET', '/upstreams')]);
    const panels = await Promise.all([
        refreshable(refresh => siteKeysPanel(site, refresh)),
        site.rules.some(rule => rule.type === 'STATIC') && refreshable(refresh => releasesPanel(base, refresh)),
        refreshable(refresh => certificatesPanel(base, refresh))]);
    return [
        head(site.name, button('删除站点', () => confirmThen('删除站点', `“${site.name}”的域名会立即停止访问,访问密钥和已发布的文件也会删除,不能恢复。`,
            '删除站点', async () => {
                await api('DELETE', base);
                say('站点已删除');
                location.hash = '#/sites';
            }), 'danger')),
        siteForm(site, upstreams, async body => {
            await api('PUT', base, body);
            say('已保存并生效');
            await render();
        }),
        ...panels
    ];
}

async function siteKeysPanel(site, refresh) {
    const base = `/sites/${site.id}/keys`;
    const keys = await api('GET', base);
    const used = site.rules.some(rule => rule.requireKey);
    return panel('访问密钥',
        h('p', {className: 'muted'}, '调用方在请求头 ', h('code', null, 'X-API-Key'), ' 里带上密钥,才能访问勾选了“访问时需要密钥”的规则。'),
        used && !keys.length && h('p', {className: 'note'}, '已有规则需要密钥,但还没有创建密钥,现在没有人能访问这些规则。'),
        !used && keys.length > 0 && h('p', {className: 'note'}, '还没有规则需要密钥,这些密钥目前不起作用。'),
        table(keys, '还没有访问密钥。',
            ['名称', key => key.name],
            ['开头', key => h('code', null, key.prefix + '…')],
            ['后端看到的名称', key => h('code', null, `site-${site.id}-key-${key.id}`)],
            ['创建时间', key => time(key.createdAt), 'time'],
            ['', key => button('删除', () => confirmThen('删除访问密钥', `使用“${key.name}”的调用方会立即无法访问。`, '删除密钥', async () => {
                await api('DELETE', `${base}/${key.id}`);
                await refresh();
            }), 'link danger'), 'actions']),
        nameForm('密钥名称', '创建密钥', async name => {
            const key = await api('POST', base, {name});
            await refresh();
            showKey(name, key.key, '访问时带上请求头 X-API-Key。');
        }));
}

/** 只有一个名称的小表单,extra 是附加的输入框。 */
function nameForm(label, submit, action, ...extra) {
    const name = h('input', {required: true, maxLength: 100});
    return h('form', {className: 'row', onsubmit: guard(() => action(name.value.trim()))},
        field(label, name, null, 'grow'), extra, h('button', null, submit));
}

async function releasesPanel(base, refresh) {
    const releases = await api('GET', base + '/releases');
    const file = h('input', {type: 'file', accept: '.zip,application/zip', required: true});
    return panel('静态文件',
        h('form', {
            className: 'row', onsubmit: guard(async () => {
                say('正在上传,完成前请不要离开');
                const release = await api('POST', base + '/releases', file.files[0]);
                say(`版本 ${release.number} 已发布`);
                await refresh();
            })
        }, field('上传 zip', file, 'index.html 要在 zip 的根目录,上传后立即生效', 'grow'), h('button', null, '上传并发布')),
        table(releases, '还没有发布过。',
            ['版本', release => release.number],
            ['文件', release => `${release.fileCount} 个,${size(release.size)}`],
            ['发布时间', release => time(release.createdAt), 'time'],
            ['', release => release.current ? state('使用中', 'good') : button('切换到此版本', async () => {
                await api('POST', `${base}/releases/${release.number}/activate`);
                say(`已切换到版本 ${release.number}`);
                await refresh();
            }, 'link'), 'actions']));
}

function certificateState(certificate) {
    const [text, tone] = CERTIFICATE[certificate.state];
    return [state(text, tone), certificate.lastError && h('div', {className: 'small muted'}, certificate.lastError)];
}

async function certificatesPanel(base, refresh) {
    const certificates = await api('GET', base + '/certificates');
    return panel('证书',
        table(certificates, '还没有开始申请证书。',
            ['域名', certificate => h('code', null, certificate.domain)],
            ['状态', certificateState],
            ['到期时间', certificate => time(certificate.expiresAt), 'time'],
            ['下次申请', certificate => time(certificate.nextAttemptAt), 'time']),
        certificates.some(certificate => certificate.lastError) && h('div', null, button('立即重试', async () => {
            await api('POST', base + '/certificates/retry');
            say('已在后台重新申请');
            await refresh();
        })));
}

// ---------- 后端 ----------

async function upstreamsPage() {
    const upstreams = await api('GET', '/upstreams');
    const admin = me.role === 'ADMIN';
    const edit = upstream => {
        const name = h('input', {value: upstream?.name ?? '', required: true, pattern: '[a-z0-9][a-z0-9\\-]{0,62}'});
        const targets = h('textarea', {value: upstream?.targets.join('\n') ?? '', required: true, rows: 4});
        open(h('form', {
            className: 'stack', onsubmit: guard(async () => {
                await api(upstream ? 'PUT' : 'POST', '/upstreams' + (upstream ? '/' + upstream.id : ''),
                    {name: name.value.trim(), targets: lines(targets.value)});
                dialog.close();
                say('后端已保存');
                await render();
            })
        }, h('h2', null, upstream ? '修改后端' : '登记后端'),
            field('名称', name, '小写字母、数字和连字符'),
            field('地址', targets, '每行一个,格式为 主机:端口'),
            h('div', {className: 'buttons'}, button('取消', () => dialog.close()), h('button', {className: 'primary'}, '保存'))));
    };
    return [head('后端', admin && button('登记后端', () => edit(), 'primary')),
        panel(null, table(upstreams, admin ? '还没有后端。登记后,站点才能把请求转发过去。' : '还没有后端,请联系管理员登记。',
            ['名称', upstream => upstream.name],
            ['地址', upstream => upstream.targets.map(target => h('div', {className: 'mono'}, target))],
            ...(admin ? [['', upstream => [button('修改', () => edit(upstream), 'link'),
                button('删除', () => confirmThen('删除后端', `后端“${upstream.name}”删除后不能恢复。`, '删除后端', async () => {
                    await api('DELETE', '/upstreams/' + upstream.id);
                    await render();
                }), 'link danger')], 'actions']] : [])))];
}

// ---------- API Key 和用户 ----------

function apiKeysPanel(title, keys, createPath) {
    const expires = h('input', {type: 'datetime-local'});
    return panel(title,
        table(keys, '还没有 API Key。',
            ['名称', key => key.name],
            ['开头', key => h('code', null, key.prefix + '…')],
            ['过期时间', key => key.expiresAt ? time(key.expiresAt) : '不过期', 'time'],
            ['最近使用', key => time(key.lastUsedAt), 'time'],
            ['', key => button('删除', () => confirmThen('删除 API Key', `“${key.name}”会立即失效。`, '删除密钥', async () => {
                await api('DELETE', '/api-keys/' + key.id);
                await render();
            }), 'link danger'), 'actions']),
        nameForm('密钥名称', '创建 API Key', async name => {
            const key = await api('POST', createPath,
                {name, expiresAt: expires.value ? new Date(expires.value).toISOString() : undefined});
            await render();
            showKey(name, key.key, '用来登录管理页面和调用管理 API。');
        }, field('过期时间(可以不填)', expires, null, 'grow')));
}

async function keysPage() {
    const keys = await api('GET', '/api-keys');
    return [head('我的 API Key'), apiKeysPanel(null, keys, '/api-keys')];
}

const roleSelect = value => {
    const select = h('select', null, h('option', {value: 'USER'}, '普通用户'), h('option', {value: 'ADMIN'}, '管理员'));
    select.value = value;
    return select;
};

async function usersPage() {
    const users = await api('GET', '/users');
    const role = roleSelect('USER');
    return [head('用户'), panel(null,
        table(users, '',
            ['用户名', user => h('a', {href: '#/users/' + user.id}, user.name)],
            ['角色', user => user.role === 'ADMIN' ? '管理员' : '普通用户'],
            ['状态', user => user.enabled ? state('启用', 'good') : state('已停用', 'bad')],
            ['创建时间', user => time(user.createdAt), 'time']),
        nameForm('用户名', '新建用户', async name => {
            const user = await api('POST', '/users', {name, role: role.value});
            say('用户已创建,请为他创建 API Key');
            location.hash = '#/users/' + user.id;
        }, field('角色', role, null, 'grow')))];
}

async function userPage(id) {
    const base = '/users/' + id;
    const [user, keys] = await Promise.all([api('GET', base), api('GET', base + '/api-keys')]);
    const role = roleSelect(user.role);
    const enabled = h('input', {type: 'checkbox', checked: user.enabled});
    const builtIn = user.id === 1;
    return [
        head(user.name, !builtIn && button('删除用户', () => confirmThen('删除用户', `“${user.name}”和他的全部 API Key 会删除,不能恢复。`,
            '删除用户', async () => {
                await api('DELETE', base);
                location.hash = '#/users';
            }), 'danger')),
        builtIn ? h('p', {className: 'muted'}, '内置管理员不能停用、降级或删除。') : h('form', {
            className: 'panel', onsubmit: guard(async () => {
                await api('PUT', base, {role: role.value, enabled: enabled.checked});
                say('用户已保存');
                await render();
            })
        }, field('角色', role), check('启用。停用后他的 API Key 立即失效,站点继续运行', enabled),
            h('div', {className: 'buttons'}, h('button', {className: 'primary'}, '保存'))),
        apiKeysPanel('API Key', keys, base + '/api-keys')
    ];
}

// ---------- 操作日志和系统状态 ----------

async function logsPage() {
    const PAGE = 100;
    const body = h('div', {className: 'stack'});
    const all = [];
    const more = button('加载更早的', load);

    async function load() {
        const last = all.at(-1);
        const page = await api('GET', `/audit-logs?limit=${PAGE}` + (last ? '&before=' + last.id : ''));
        all.push(...page);
        more.hidden = page.length < PAGE;
        body.replaceChildren(table(all, '还没有操作记录。',
            ['时间', log => time(log.createdAt), 'time'],
            ['用户', log => log.user],
            ['操作', log => [h('code', null, `${log.method} ${log.path}`), log.detail && h('div', {className: 'small muted'}, log.detail)]],
            ['结果', log => state(String(log.status), log.status < 400 ? 'good' : 'bad')],
            ['IP', log => h('code', null, log.ip)]));
    }

    await load();
    return [head('操作日志'), panel(null, body, h('div', null, more))];
}

async function statusPage() {
    const status = await api('GET', '/system/status');
    const admin = status.adminDomain;
    const rows = [
        ['Kong', status.kongReachable ? state('正常', 'good') : state('无法连接', 'bad')],
        ['配置', status.inSync ? state('与数据库一致', 'good') : state('与数据库不一致,每分钟自动修复一次', 'bad')],
        ['证书签发', status.acme.enabled ? state('已启用', 'good') : state('未启用', 'warn')],
        ['证书机构', h('code', null, status.acme.directory)],
        ['管理域名', admin ? h('code', null, admin.domain) : '没有设置']
    ];
    if (admin) {
        rows.push(['允许的 IP', admin.allow.length ? h('code', null, admin.allow.join(', ')) : '不限制'],
            ['管理域名的证书', admin.certificate ? certificateState(admin.certificate) : state('还没有开始申请', 'warn')]);
    }
    return [head('系统状态', button('刷新', render)), panel(null, table(rows, '', ['项目', row => row[0]], ['状态', row => row[1]]),
        admin?.certificate?.lastError && h('div', null, button('重新申请管理域名的证书', async () => {
            await api('POST', '/system/certificate/retry');
            say('已在后台重新申请');
            await render();
        })))];
}

// ---------- 路由 ----------

const NAV = [['sites', '站点'], ['upstreams', '后端'], ['keys', '我的 API Key'],
    ['users', '用户', true], ['logs', '操作日志', true], ['status', '系统状态', true]];
const PAGES = [
    [/^sites$/, sitesPage], [/^sites\/new$/, newSitePage], [/^sites\/(\d+)$/, sitePage],
    [/^upstreams$/, upstreamsPage], [/^keys$/, keysPage],
    [/^users$/, usersPage], [/^users\/(\d+)$/, userPage], [/^logs$/, logsPage], [/^status$/, statusPage]];

function renderBar(path) {
    bar.hidden = !me;
    if (!me) return;
    bar.replaceChildren(h('strong', null, '网关管理'),
        h('nav', {'aria-label': '主导航'}, NAV.filter(([, , admin]) => !admin || me.role === 'ADMIN').map(([id, text]) =>
            h('a', {href: '#/' + id, 'aria-current': path.split('/')[0] === id ? 'page' : null}, text))),
        h('div', {className: 'who'}, h('a', {href: '/ui/docs', target: '_blank', rel: 'noopener'}, 'API 文档'),
            h('span', {className: 'muted'}, me.name), button('退出', logout, 'link')));
}

async function render() {
    const current = ++visit;
    const path = location.hash.replace(/^#\//, '') || 'sites';
    renderBar(path);
    if (!me) return loginPage();
    const [pattern, page] = PAGES.find(([regex]) => regex.test(path)) ?? [/^/, sitesPage];
    let content;
    try {
        content = await page(...(pattern.exec(path)?.slice(1) ?? []));
    } catch (error) {
        if (!me) return; // 密钥失效,已经回到登录页
        content = [head('无法显示'), panel(null, h('p', null, error.message), h('div', null, button('重试', render)))];
    }
    if (current === visit) main.replaceChildren(...content.filter(Boolean));
}

addEventListener('hashchange', () => {
    if (dialog.open) dialog.close();
    render();
});

if (sessionStorage.getItem(KEY)) {
    try {
        me = await api('GET', '/me');
    } catch (error) {
        sessionStorage.removeItem(KEY);
        say(error.message);
    }
}
await render();

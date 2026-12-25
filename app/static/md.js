// MemoShot mini Markdown renderer (escape-first, no dependencies)
// Supports: headings, bold, italic, strikethrough, inline code, code blocks,
// lists (incl. task markers), blockquotes, links, images, tables, hr.
function renderMd(src) {
  if (!src) return '';
  const esc = s => s.replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const lines = esc(src).split('\n');
  const inline = s => {
    const codes = [];
    s = s.replace(/`([^`]+)`/g, (m, c) => { codes.push(c); return '\u0001' + (codes.length - 1) + '\u0002'; });
    s = s.replace(/!\[([^\]]*)\]\((https?:[^)\s]+)\)/g, '<img loading="lazy" src="$2" alt="$1">');
    s = s.replace(/\[([^\]]+)\]\((https?:[^)\s]+|mailto:[^)\s]+)\)/g, '<a href="$2" target="_blank" rel="noopener">$1</a>');
    s = s.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>').replace(/__([^_]+)__/g, '<strong>$1</strong>');
    s = s.replace(/(^|[^*])\*([^*\n]+)\*/g, '$1<em>$2</em>').replace(/~~([^~]+)~~/g, '<del>$1</del>');
    s = s.replace(/\u0001(\d+)\u0002/g, (m, n) => '<code class="ic" title="点击复制">' + codes[+n] + '</code>');
    return s;
  };
  let html = '', i = 0, listType = null, para = [];
  const flushPara = () => { if (para.length) { html += '<p>' + para.map(inline).join('<br>') + '</p>'; para = []; } };
  const closeList = () => { if (listType) { html += '</' + listType + '>'; listType = null; } };
  while (i < lines.length) {
    const ln = lines[i];
    if (/^```/.test(ln)) {
      flushPara(); closeList();
      const lang = ln.replace(/^```/, '').trim().split(/\s+/)[0].replace(/[^a-zA-Z0-9+#.-]/g, '');
      const buf = []; i++;
      while (i < lines.length && !/^```/.test(lines[i])) { buf.push(lines[i]); i++; }
      i++;
      html += '<div class="codeblock"><div class="code-head"><span class="code-lang">' + (lang || 'code') +
        '</span><button type="button" class="code-copy" title="复制代码">⧉ 复制</button></div>' +
        '<pre><code>' + buf.join('\n') + '</code></pre></div>';
      continue;
    }
    const h = ln.match(/^(#{1,6})\s+(.*)/);
    if (h) { flushPara(); closeList(); const lv = Math.min(h[1].length + 1, 6); html += '<h' + lv + '>' + inline(h[2]) + '</h' + lv + '>'; i++; continue; }
    if (/^\s*(-{3,}|\*{3,})\s*$/.test(ln)) { flushPara(); closeList(); html += '<hr>'; i++; continue; }
    if (/^\|.*\|$/.test(ln) && i + 1 < lines.length && lines[i + 1].includes('-') && /^\|?[\s:|-]+\|?$/.test(lines[i + 1])) {
      flushPara(); closeList();
      const cells = r => r.replace(/^\||\|$/g, '').split('|').map(c => c.trim());
      const head = cells(ln); i += 2; const rows = [];
      while (i < lines.length && /^\|.*\|$/.test(lines[i])) { rows.push(cells(lines[i])); i++; }
      html += '<table><thead><tr>' + head.map(c => '<th>' + inline(c) + '</th>').join('') + '</tr></thead><tbody>' +
        rows.map(r => '<tr>' + r.map(c => '<td>' + inline(c) + '</td>').join('') + '</tr>').join('') + '</tbody></table>';
      continue;
    }
    const q = ln.match(/^&gt;\s?(.*)/);
    if (q) {
      flushPara(); closeList();
      const buf = [q[1]]; i++;
      while (i < lines.length) { const m = lines[i].match(/^&gt;\s?(.*)/); if (!m) break; buf.push(m[1]); i++; }
      html += '<blockquote>' + buf.map(inline).join('<br>') + '</blockquote>';
      continue;
    }
    const ul = ln.match(/^\s*[-*+]\s+(.*)/), ol = ln.match(/^\s*\d+[.)]\s+(.*)/);
    if (ul || ol) {
      flushPara();
      const t = ul ? 'ul' : 'ol';
      if (listType !== t) { closeList(); html += '<' + t + '>'; listType = t; }
      let item = inline((ul || ol)[1]);
      item = item.replace(/^\[x\] /i, '☑ ').replace(/^\[ \] /, '☐ ');
      html += '<li>' + item + '</li>'; i++; continue;
    }
    if (!ln.trim()) { flushPara(); closeList(); i++; continue; }
    para.push(ln); i++;
  }
  flushPara(); closeList();
  return html;
}

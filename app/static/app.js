let mode='note',filter='',editingId=null,lastData=[];const $=s=>document.querySelector(s);
$('#langSel').value=LANG;$('#langSel').onchange=e=>setLang(e.target.value);
document.querySelectorAll('.tab').forEach(b=>b.onclick=()=>{document.querySelectorAll('.tab').forEach(x=>x.classList.remove('active'));b.classList.add('active');mode=b.dataset.mode;$('#urlRow').hidden=mode!=='bookmark'&&!$('#urlInput').value;$('#content').placeholder=t(mode==='bookmark'?'bookmarkPh':'notePh');$('#previewBtn').style.display=mode==='note'&&!mdBarOn?'':'none';$('#mdToggle').style.display=mode==='note'?'':'none';if(mode!=='note'){$('#mdBar').classList.add('hidden');$('#editSplit').classList.remove('split');$('#mdPreview').classList.add('hidden');if(previewOn)setPreview(false)}else if(mdBarOn)applyMdMode()});
document.querySelectorAll('.filters button[data-f]').forEach(b=>b.onclick=()=>{document.querySelectorAll('.filters button[data-f]').forEach(x=>x.classList.remove('active'));b.classList.add('active');filter=b.dataset.f;load()});
$('#search').oninput=()=>load();
$('#themeBtn').onclick=()=>{document.body.classList.toggle('dark');localStorage.theme=document.body.classList.contains('dark')?'dark':'light'};if(localStorage.theme==='dark'||(!localStorage.theme&&matchMedia('(prefers-color-scheme: dark)').matches))document.body.classList.add('dark');
let pendingAtts=[];
function renderAtts(){$('#attachPreview').innerHTML=pendingAtts.map((a,i)=>`<span class="attach-chip">${a.is_image?'🖼️':'📄'} ${esc(a.name)} <button onclick="pendingAtts.splice(${i},1);renderAtts()">✕</button></span>`).join('')}
$('#attachBtn').onclick=()=>$('#fileInput').click();
$('#fileInput').onchange=async e=>{for(const f of e.target.files){const fd=new FormData();fd.append('file',f);const r=await fetch('/api/upload',{method:'POST',body:fd});if(r.status===401){location.href='/login';return}const j=await r.json();if(j.url)pendingAtts.push(j);else alert(j.error||'upload failed')}renderAtts();e.target.value=''};
$('#linkBtn').onclick=()=>{$('#urlRow').hidden=!$('#urlRow').hidden;if(!$('#urlRow').hidden)$('#urlInput').focus()};
async function api(u,o={}){const r=await fetch(u,{headers:{'Content-Type':'application/json'},...o});if(r.status===401){location.href='/login';return[]}return r.json()}
async function save(){const content=$('#content').value.trim();const url=$('#urlInput').value.trim();if(editingId){if(!content)return;$('#saveBtn').textContent='…';await api('/api/items/'+editingId,{method:'PATCH',body:JSON.stringify({content})});editingId=null;$('#content').value='';$('#urlInput').value='';$('#urlRow').hidden=true;$('#saveBtn').textContent=t('save');load();return}if(mode==='note'&&!content)return;if(mode==='bookmark'&&!url)return alert('URL?');$('#saveBtn').textContent='…';const _r=await api('/api/items',{method:'POST',body:JSON.stringify({type:mode,content,url,attachments:pendingAtts})});if(_r&&_r.duplicate){alert('这个链接你已经存过了（'+((_r.item&&_r.item.created_at)||'').slice(0,10)+'），没有重复保存');$('#search').value=(_r.item&&_r.item.title)||url}pendingAtts=[];renderAtts();$('#content').value='';$('#urlInput').value='';$('#saveBtn').textContent=t('save');load()}
$('#saveBtn').onclick=save;$('#content').addEventListener('keydown',e=>{if(e.key==='Enter'&&(e.metaKey||e.ctrlKey))save()});
async function act(id,patch){await api('/api/items/'+id,{method:'PATCH',body:JSON.stringify(patch)});load()}
async function del(id){if(confirm('Delete?')){await api('/api/items/'+id,{method:'DELETE'});load()}}
async function refetch(id){await api('/api/items/'+id+'/refetch',{method:'POST'});load()}
function host(u){try{return new URL(u).hostname}catch(e){return ''}}
let pageOffset=0,hasMore=false,loadingMore=false;
async function load(append){if(!$('#list').innerHTML)$('#list').innerHTML='<div class="skel"></div><div class="skel"></div><div class="skel"></div>';let qs=new URLSearchParams();if($('#search').value)qs.set('q',$('#search').value);if(filter==='note'||filter==='bookmark')qs.set('type',filter);else if(filter)qs.set('status',filter);qs.set('limit','100');qs.set('offset',String(append?pageOffset:0));const page=await api('/api/items?'+qs);const data=append?lastData.concat(page):page;pageOffset=(append?pageOffset:0)+page.length;hasMore=page.length===100;const st=await api('/api/stats');if(!st||!st.total&&st.total!==0)return;$('#stats').innerHTML=`<div class="segbar"><div class="seg"><b>${st.total}</b><span>${t('total')}</span></div><div class="seg"><b>${st.notes}</b><span>${t('notes')}</span></div><div class="seg"><b>${st.bookmarks}</b><span>${t('bookmarks')}</span></div><div class="seg${st.unread?' hot':''}"><b>${st.unread}</b><span>${t('unread')}</span></div><div class="seg"><b>${st.favorites||0}</b><span>收藏</span></div><div class="seg"><b>${st.week_new||0}</b><span>本周新增</span></div></div>`;$('#tags').innerHTML=Object.entries(st.tags||{}).map(([tg,n])=>`<span class="tag" onclick="document.getElementById('search').value='${tg}';load()">#${tg} ${n}</span>`).join('');
lastData=data;$('#list').innerHTML=data.length?data.map(i=>`<div class="card${i.type==='bookmark'&&i.read_status!=='read'?' unread-card':''}">${batchMode?`<label class="selbox"><input type="checkbox" class="sel" value="${i.id}" onchange="batchCountUpdate()"></label>`:''}${i.has_thumb?`<img class="thumb" loading="lazy" src="/thumb/${i.id}" alt="" onerror="this.remove()">`:(i.type==='bookmark'?`<div class="thumb-ph">🔖</div>`:'')}<div class="card-main">${i.fetch_failed?'<div class="fail-badge">⚠️ 抓取失败 · 用 ⋯ 菜单重抓</div>':''}<div class="muted meta-line"><span>${i.pinned?'📌 ':''}${i.type==='bookmark'?'🔖':'✍️'} ${host(i.url)||''} · ${relTime(i.created_at)}</span>${readMins(i)?`<span class="rt">~${readMins(i)} min</span>`:''}</div>${i.title?`<h3>${hl(i.title)}</h3>`:''}${i.url?`<a class="url" href="${i.url}" target="_blank" rel="noopener">${esc(i.url)}</a>`:''}${i.type==='note'?noteHtml(i):`<p class="desc">${hl(i.content||i.description||'')}</p>`}<div>${(i.tags||[]).map(tg=>`<span class="tag">#${tg}</span>`).join('')}</div>${(i.attachments&&i.attachments.length)?`<div class="atts">${i.attachments.map(a=>a.is_image?`<img loading="lazy" src="${a.url}" alt="${esc(a.name)}" onclick="showImg('${a.url}')">`:`<a class="att-file" href="${a.url}" target="_blank">📄 ${esc(a.name)}</a>`).join('')}</div>`:''}${i.type==='bookmark'&&i.read_progress>0&&i.read_progress<100?`<div class="pbar"><i style="width:${i.read_progress}%"></i></div>`:''}<div class="actions">${i.url?`<a href="/reader/${i.id}"><button>📖 ${t('reader')}</button></a>${i.snapshot_file?`<a href="/snapshot/${i.id}" target="_blank"><button>📸 ${t('snapshot')}</button></a>`:''}${i.type==='bookmark'&&i.read_status!=='read'?`<button onclick="act(${i.id},{read_status:'read'})">${t('markRead')}</button>`:''}`:''}${i.type==='note'?`<button onclick="editItem(${i.id})">✏️ ${t('edit')}</button>`:''}<span class="card-menu-wrap"><button onclick="toggleCardMenu(event,this)">⋯</button><span class="card-menu">${i.type==='bookmark'?`<button onclick="editItem(${i.id})">✏️ ${t('edit')}</button>`:''}${i.url?`<button onclick="refetch(${i.id})">↻ ${t('refetch')}</button>`:''}<button onclick="act(${i.id},{pinned:${!i.pinned}})">${i.pinned?'✓ ':''}${t('pin')}</button><button onclick="act(${i.id},{favorite:${!i.favorite}})">${i.favorite?'✓ ':''}${t('fav')}</button><button onclick="act(${i.id},{archived:${!i.archived}})">${t('archive')}</button><button class="danger" onclick="del(${i.id})">${t('del')}</button></span></span></div></div></div>`).join(''):`<p class="muted">${t('empty')}</p>`}
function esc(s){return (s||'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]))}
$('#randomBtn').onclick=async()=>{const d=await api('/api/items?status=all');if(d.length){const i=d[Math.floor(Math.random()*d.length)];alert((i.title||i.content||i.url||'').slice(0,300))}};
$('#exportBtn').onclick=async()=>{const d=await api('/api/export');const a=document.createElement('a');a.href=URL.createObjectURL(new Blob([JSON.stringify(d,null,2)],{type:'application/json'}));a.download='memoshot-export.json';a.click()};
const sp=new URLSearchParams(location.search);if(sp.get('share_url')){document.querySelector('[data-mode="bookmark"]').click();$('#urlInput').value=decodeURIComponent(sp.get('share_url'));$('#content').value=sp.get('share_title')||''}

function editItem(id){const i=lastData.find(x=>x.id===id);if(!i)return;editingId=id;document.querySelector('[data-mode="note"]').click();$('#content').value=i.content||'';if(i.url){$('#urlInput').value=i.url;$('#urlRow').hidden=false}else{$('#urlInput').value='';$('#urlRow').hidden=true}$('#saveBtn').textContent='✏️ '+t('edit');window.scrollTo({top:0,behavior:'smooth'});$('#content').focus();refreshPreview()}
const menuBtn=$('#menuBtn'),menuEl=$('#menu');if(menuBtn&&menuEl){menuBtn.onclick=e=>{e.stopPropagation();menuEl.classList.toggle('open')};document.addEventListener('click',e=>{if(!menuEl.contains(e.target))menuEl.classList.remove('open')})}
function relTime(iso){const s=(Date.now()-new Date(iso).getTime())/1000;if(s<60)return '刚刚';if(s<3600)return Math.floor(s/60)+' 分钟前';if(s<86400)return Math.floor(s/3600)+' 小时前';if(s<86400*30)return Math.floor(s/86400)+' 天前';return new Date(iso).toLocaleDateString()}
function hl(text){const q=$('#search').value.trim();const e=esc(text||'');if(!q)return e;try{return e.replace(new RegExp('('+q.replace(/[.*+?^${}()|[\]\\]/g,'\\$&')+')','gi'),'<mark>$1</mark>')}catch(err){return e}}
function toggleCardMenu(e,btn){e.stopPropagation();const m=btn.nextElementSibling;const was=m.classList.contains('open');document.querySelectorAll('.card-menu.open').forEach(x=>x.classList.remove('open'));if(!was)m.classList.add('open')}
document.addEventListener('click',()=>document.querySelectorAll('.card-menu.open').forEach(x=>x.classList.remove('open')));
function showImg(u){$('#lightboxImg').src=u;$('#lightbox').classList.add('open')}
$('#toTop').onclick=()=>window.scrollTo({top:0,behavior:'smooth'});
$('#fabNew').onclick=()=>{window.scrollTo({top:0,behavior:'smooth'});setTimeout(()=>$('#content').focus(),350)};
addEventListener('scroll',()=>$('#toTop').classList.toggle('show',scrollY>600),{passive:true});
let batchMode=false;
function toggleBatch(force){batchMode=(force!==undefined)?force:!batchMode;document.getElementById('batchBar').classList.toggle('hidden',!batchMode);if(!batchMode)document.querySelectorAll('.sel').forEach(c=>c.checked=false);load()}
function batchCountUpdate(){const n=document.querySelectorAll('.sel:checked').length;$('#batchCount').textContent='已选 '+n}
async function batchAct(kind){const ids=[...document.querySelectorAll('.sel:checked')].map(c=>+c.value);if(!ids.length)return;if(kind==='del'&&!confirm('删除选中的 '+ids.length+' 条？（会先进回收站）'))return;for(const id of ids){if(kind==='read')await api('/api/items/'+id,{method:'PATCH',headers:{'Content-Type':'application/json'},body:JSON.stringify({read_status:'read'})});else if(kind==='archive')await api('/api/items/'+id,{method:'PATCH',headers:{'Content-Type':'application/json'},body:JSON.stringify({archived:1})});else if(kind==='del')await api('/api/items/'+id,{method:'DELETE'})}toggleBatch(false);loadStats()}
$('#batchBtn').onclick=()=>toggleBatch();
$('#densityBtn').onclick=()=>{const on=document.body.classList.toggle('compact');localStorage.density=on?'compact':'cozy'};
if(localStorage.density==='compact')document.body.classList.add('compact');
let insLoaded=false;
$('#insBtn').onclick=async()=>{const p=$('#insPanel');p.classList.toggle('hidden');if(p.classList.contains('hidden')||insLoaded)return;insLoaded=true;const d=await api('/api/insights');if(!d||!d.days)return;const max=Math.max(...d.days.map(x=>x.count),1);const diff=d.prev_week?Math.round((d.week-d.prev_week)/d.prev_week*100):null;p.innerHTML='<div class="ins-stats"><div><b>'+d.week+' 条</b><span>近 7 天新增'+(diff===null?'':' · 环比 '+(diff>=0?'+':'')+diff+'%')+'</span></div><div><b>'+d.read_rate+'%</b><span>书签已读率</span></div><div><b>'+(d.oldest_unread_days===null||d.oldest_unread_days===undefined?'—':d.oldest_unread_days+' 天')+'</b><span>未读最久 · 别再囤啦</span></div></div><div class="ins-bars">'+d.days.map(x=>'<div class="ins-col"><b>'+x.count+'</b><div class="ins-bar" style="height:'+Math.max(6,Math.round(x.count/max*100))+'%"></div><span>'+x.date.slice(5)+'</span></div>').join('')+'</div>'};
document.addEventListener('keydown',e=>{const tag=(e.target.tagName||'').toLowerCase();if(e.key==='Escape'){document.querySelectorAll('.card-menu.open').forEach(x=>x.classList.remove('open'));const m=document.getElementById('menu');if(m)m.classList.remove('open');return}if(tag==='input'||tag==='textarea'||e.target.isContentEditable)return;if(e.key==='/'){e.preventDefault();$('#search').focus()}else if(e.key==='n'||e.key==='N'){e.preventDefault();scrollTo({top:0,behavior:'smooth'});$('#content').focus()}});
applyI18n();load();

const _loadPaged=load;
load=async function(append){await _loadPaged(append);const b=document.getElementById('moreBtn');if(b)b.classList.toggle('hidden',!hasMore);if(!append)loadContinue()};
async function loadMore(){if(!hasMore||loadingMore)return;loadingMore=true;await load(true);loadingMore=false}
addEventListener('scroll',()=>{if(innerHeight+scrollY>document.body.scrollHeight-700)loadMore()},{passive:true});
async function loadContinue(){const w=$('#continueWrap'),h=$('#continueHero');const d=await api('/api/items?progress=1');if(!d||!d.length){w.classList.add('hidden');if(h)h.classList.add('hidden');return}const f=d[0],rest=d.slice(1);if(h){const remain=f.reading_minutes?Math.max(1,Math.round(f.reading_minutes*(100-f.read_progress)/100)):null;h.classList.remove('hidden');h.innerHTML=`<div class="hero">${f.has_thumb?`<img class="hero-img" src="/thumb/${f.id}" alt="" onerror="this.remove()">`:''}<div class="hero-main"><div class="hero-label">继 续 阅 读</div><div class="hero-title">${esc(f.title||f.url)}</div><div class="hero-meta">上次读到 ${f.read_progress}%${remain?' · 还剩约 '+remain+' 分钟':''}</div><div class="hero-bar"><i style="width:${f.read_progress}%"></i></div></div><a class="hero-btn" href="/reader/${f.id}">接着读</a></div>`}if(rest.length){w.classList.remove('hidden');$('#continueRow').innerHTML=rest.map(i=>`<a class="cont-card" href="/reader/${i.id}">${i.has_thumb?`<img src="/thumb/${i.id}" alt="" onerror="this.remove()">`:''}<span class="cont-t">${esc(i.title||i.url)}</span><span class="cont-bar"><i style="width:${i.read_progress}%"></i></span><span class="cont-p">${i.read_progress}%</span></a>`).join('')}else w.classList.add('hidden')}

loadContinue();

function dismissDigest(){const b=$('#digestBanner');if(b)b.style.display='none';localStorage.setItem('digestOff','1')}
if(localStorage.getItem('digestOff')==='1'){const b=$('#digestBanner');if(b)b.style.display='none'}

// markdown preview in composer
let previewOn=false;
function setPreview(on){previewOn=on;$('#mdPreview').classList.toggle('hidden',!on);$('#content').classList.toggle('hidden',on);$('#previewBtn').textContent=on?'✏️ 编辑':'👁 预览';if(on)$('#mdPreview').innerHTML=renderMd($('#content').value)||'<p class="muted">（空）</p>'}
$('#previewBtn').onclick=()=>setPreview(!previewOn);

// note body with expand/collapse for long notes
function noteHtml(i){const c=i.content||'';const long=c.length>260||(c.match(/\n/g)||[]).length>7;const searching=!!$('#search').value.trim();const click=long?' onclick="if(this.classList.contains(\'clamp\'))this.nextElementSibling.click()"':'';
const body=searching?`<p class="desc note-body${long?' clamp':''}"${click}>${hl(c)}</p>`:`<div class="desc md note-body${long?' clamp':''}"${click}>${renderMd(c)}</div>`;
return body+(long?'<button class="expand-btn" onclick="toggleNoteExpand(this)">展开全文 ▾</button>':'')}
function refreshPreview(){if(previewOn||mdBarOn)$('#mdPreview').innerHTML=renderMd($('#content').value)||'<p class="muted">（空）</p>'}
function toggleNoteExpand(btn){const b=btn.previousElementSibling;const open=!b.classList.toggle('clamp');btn.textContent=open?'收起 ▴':'展开全文 ▾'}
// markdown editor toolbar
let mdBarOn=localStorage.getItem('mdBar')==='1';
function mdWrap(before,after,ph){const ta=$('#content');const st=ta.selectionStart,en=ta.selectionEnd;const sel=ta.value.slice(st,en)||ph||'';ta.setRangeText(before+sel+after,st,en,'end');ta.focus();refreshPreview()}
function mdLines(fn){const ta=$('#content');const st=ta.selectionStart,en=ta.selectionEnd;const v=ta.value;const ls=v.lastIndexOf('\n',st-1)+1;const seg=v.slice(ls,en);ta.setRangeText(seg.split('\n').map(fn).join('\n'),ls,en,'end');ta.focus();refreshPreview()}
function mdInsert(kind){const ta=$('#content');if(kind==='bold')mdWrap('**','**','粗体');else if(kind==='italic')mdWrap('*','*','斜体');else if(kind==='strike')mdWrap('~~','~~','删除线');else if(kind==='code')mdWrap('`','`','code');else if(kind==='pre')mdWrap('```\n','\n```','code');else if(kind==='link')mdWrap('[','](https://)','链接文字');else if(kind==='h')mdLines(l=>'## '+l);else if(kind==='ul')mdLines(l=>'- '+l);else if(kind==='task')mdLines(l=>'- [ ] '+l);else if(kind==='quote')mdLines(l=>'> '+l);else if(kind==='ol'){let n=0;mdLines(l=>{n++;return n+'. '+l})}else if(kind==='hr'){const st=ta.selectionStart;ta.setRangeText('\n---\n',st,ta.selectionEnd,'end');ta.focus();refreshPreview()}else if(kind==='table'){const st=ta.selectionStart;ta.setRangeText('\n| 列1 | 列2 |\n|---|---|\n| 内容 | 内容 |\n',st,ta.selectionEnd,'end');ta.focus();refreshPreview()}}
$('#mdToggle').onclick=()=>{mdBarOn=!mdBarOn;localStorage.setItem('mdBar',mdBarOn?'1':'0');applyMdMode()};
function applyMdMode(){$('#content').classList.toggle('mono',mdBarOn);$('#mdBar').classList.toggle('hidden',!mdBarOn);$('#mdToggle').classList.toggle('on',mdBarOn);$('#editSplit').classList.toggle('split',mdBarOn);if(mdBarOn){if(previewOn)setPreview(false);$('#mdPreview').classList.remove('hidden');$('#previewBtn').style.display='none';refreshPreview()}else{$('#mdPreview').classList.add('hidden');$('#previewBtn').style.display=''}}
if(mdBarOn)applyMdMode()

function readMins(i){if(i.type==='bookmark')return i.reading_minutes||0;const n=(i.content||'').length;return n?Math.max(1,Math.ceil(n/400)):0}

$('#content').addEventListener('input',refreshPreview);

// code copy: block button (top-right) + inline code click
function copyText(t,el){
  const done=()=>{
    if(el.classList.contains('code-copy')){const o=el.textContent;el.textContent='✓ 已复制';el.classList.add('ok');setTimeout(()=>{el.textContent=o;el.classList.remove('ok')},1500)}
    else{el.classList.add('copied');setTimeout(()=>el.classList.remove('copied'),1200)}
  };
  const fallback=()=>{const ta=document.createElement('textarea');ta.value=t;ta.style.position='fixed';ta.style.opacity='0';document.body.appendChild(ta);ta.select();try{document.execCommand('copy')}catch(e){}ta.remove();done()};
  if(navigator.clipboard&&window.isSecureContext)navigator.clipboard.writeText(t).then(done).catch(fallback);else fallback();
}
document.addEventListener('click',e=>{
  const btn=e.target.closest('.code-copy');
  if(btn){e.preventDefault();e.stopPropagation();const c=btn.closest('.codeblock').querySelector('pre code');copyText(c?c.innerText:'',btn);return}
  const ic=e.target.closest('.md code.ic');
  if(ic){e.preventDefault();e.stopPropagation();copyText(ic.innerText,ic)}
},true);

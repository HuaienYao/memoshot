function fmtB(n){return n>1e9?(n/1e9).toFixed(2)+' GB':n>1e6?(n/1e6).toFixed(1)+' MB':n>1e3?(n/1e3).toFixed(1)+' KB':n+' B'}
function fmtRate(n){return fmtB(n)+'/s'}
async function loadSys(){try{const s=await (await fetch('/api/system')).json();const g=document.getElementById('sysGrid');if(!g)return;
g.innerHTML=`<div class="sys-item"><span>CPU</span><b>${s.cpu_pct}%</b><small>负载 ${s.load.map(x=>x.toFixed(2)).join(' / ')}</small></div>
<div class="sys-item"><span>内存</span><b>${s.memory.pct||0}%</b><small>${s.memory.used_mb||0} / ${s.memory.total_mb||0} MB</small></div>
<div class="sys-item"><span>硬盘（数据盘）</span><b>${s.disk.pct}%</b><small>已用 ${fmtB(s.disk.used)} / 共 ${fmtB(s.disk.total)} · 剩余 ${fmtB(s.disk.free)}</small></div>
<div class="sys-item"><span>网络速率</span><b>↓ ${fmtRate(s.network.rx_bps)} ↑ ${fmtRate(s.network.tx_bps)}</b><small>累计 ↓ ${fmtB(s.network.rx_total)} ↑ ${fmtB(s.network.tx_total)}</small></div>`;
const df=document.getElementById('diskFill');if(df)df.style.width=s.disk.pct+'%';
const dt=document.getElementById('diskText');if(dt)dt.textContent=`硬盘已用 ${s.disk.pct}% · 剩余 ${fmtB(s.disk.free)}`;
const sz=document.getElementById('sizeText');if(sz)sz.textContent=`MemoShot 数据占用：附件 ${fmtB(s.data_sizes.uploads)} · 快照 ${fmtB(s.data_sizes.snapshots)} · 缩略图 ${fmtB(s.data_sizes.thumbnails)} · 数据库 ${fmtB(s.data_sizes.db)}`;
}catch(e){}}
loadSys();setInterval(loadSys,5000);

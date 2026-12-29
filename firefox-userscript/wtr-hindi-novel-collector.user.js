// ==UserScript==
// @name         WTR-LAB Hindi Novel Collector
// @namespace    local.novel.collector
// @version      0.1.0
// @description  Collects translated chapter text from pages already translated by Firefox.
// @match        https://wtr-lab.com/en/novel/*
// @grant        none
// @run-at       document-idle
// ==/UserScript==

(() => {
  "use strict";
  const KEY = "wtrHindiCollector.v1";
  const state = () => {
    try { return JSON.parse(localStorage.getItem(KEY) || "{}"); }
    catch (_) { return {}; }
  };
  const save = s => localStorage.setItem(KEY, JSON.stringify(s));
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const clean = s => (s || "").replace(/\\u00a0/g, " ").replace(/[ \\t]+/g, " ").replace(/\\n{3,}/g, "\\n\\n").trim();

  function chapterRoot() {
    const selectors = ["article", "[class*='chapter-content']", "[class*='chapter_content']", "[id*='chapter-content']", "main"];
    for (const sel of selectors) {
      const nodes = [...document.querySelectorAll(sel)];
      const best = nodes.map(n => ({n, t: clean(n.innerText)})).filter(x => x.t.length > 500).sort((a,b) => b.t.length-a.t.length)[0];
      if (best) return best.n;
    }
    return document.body;
  }

  function extract() {
    const root = chapterRoot();
    const clone = root.cloneNode(true);
    clone.querySelectorAll("script,style,noscript,nav,header,footer,button,form,aside,[aria-hidden='true'],.ads,.advertisement").forEach(n => n.remove());
    const lines = clean(clone.innerText).split("\\n").map(x => x.trim()).filter(Boolean);
    const filtered = lines.filter(line => !/^(previous|next|table of contents|comments|login|sign up|share|chapter list)$/i.test(line));
    return filtered.join("\\n\\n");
  }

  function nextChapter() {
    const links = [...document.querySelectorAll("a[href]")];
    const rel = links.find(a => (a.getAttribute("rel") || "").toLowerCase().includes("next"));
    const candidates = links.filter(a => /next chapter|next|下一章/i.test(clean(a.innerText)) || /chapter[-_/]?\\d+/i.test(a.href));
    const chosen = rel || candidates.find(a => /next chapter|next/i.test(clean(a.innerText))) || null;
    if (!chosen) return null;
    const u = new URL(chosen.href, location.href);
    if (u.hostname !== location.hostname || !u.pathname.includes("/en/novel/")) return null;
    return u.href;
  }

  function isHindi(text) {
    const devanagari = (text.match(/[\\u0900-\\u097F]/g) || []).length;
    const latin = (text.match(/[A-Za-z]/g) || []).length;
    return devanagari >= 30 && devanagari > latin * 0.15;
  }

  function panel() {
    if (document.getElementById("wtr-hindi-collector")) return;
    const box = document.createElement("section");
    box.id = "wtr-hindi-collector";
    box.style.cssText = "position:fixed;z-index:2147483647;right:10px;bottom:12px;width:min(310px,calc(100vw - 20px));background:#171923;color:#fff;padding:12px;border:1px solid #596273;border-radius:12px;font:14px system-ui;box-shadow:0 4px 20px #0008";
    box.innerHTML = `
      <div style="font-weight:700;margin-bottom:8px">Hindi Novel Collector</div>
      <label>Chapters to collect <input id="wtr-count" type="number" min="1" max="200" value="50" style="width:72px;margin-left:8px"></label>
      <div id="wtr-status" style="margin:9px 0;line-height:1.4">Ready. First translate this page in Firefox.</div>
      <div style="display:flex;gap:6px;flex-wrap:wrap">
        <button id="wtr-start">Start / Resume</button><button id="wtr-stop">Stop</button><button id="wtr-save">Save TXT</button><button id="wtr-clear">Clear</button>
      </div>`;
    document.body.appendChild(box);
    const status = t => { box.querySelector("#wtr-status").textContent = t; };
    const s = state();
    if (s.running) status(`Resuming: ${(s.chapters||[]).length}/${s.target||50}. Translate page if needed.`);
    box.querySelector("#wtr-start").onclick = async () => {
      const current = state();
      current.running = true;
      current.target = Math.max(1, Math.min(200, Number(box.querySelector("#wtr-count").value) || 50));
      current.chapters = current.chapters || [];
      current.visited = current.visited || [];
      save(current);
      await processPage(status);
    };
    box.querySelector("#wtr-stop").onclick = () => { const x=state(); x.running=false; save(x); status("Paused. Tap Start / Resume to continue."); };
    box.querySelector("#wtr-save").onclick = () => downloadTxt(status);
    box.querySelector("#wtr-clear").onclick = () => { if(confirm("Delete collected chapters?")) { localStorage.removeItem(KEY); status("Collection cleared."); } };
  }

  async function processPage(status) {
    let s = state();
    if (!s.running) return;
    await sleep(900);
    const text = extract();
    if (!isHindi(text)) {
      status("Firefox Hindi translation is not detected. Use Firefox menu → Translate page → Hindi, then tap Start / Resume.");
      return;
    }
    if (s.visited?.includes(location.href)) {
      status("This chapter was already collected. Looking for next chapter…");
    } else {
      const title = clean(document.querySelector("h1")?.innerText || document.title);
      s.chapters = s.chapters || [];
      s.visited = s.visited || [];
      s.chapters.push({title, url:location.href, text});
      s.visited.push(location.href);
      save(s);
      status(`Collected ${s.chapters.length}/${s.target}. Finding next chapter…`);
    }
    s = state();
    if (s.chapters.length >= s.target) {
      s.running = false; save(s); status(`Done: ${s.chapters.length} chapters. Tap Save TXT.`); return;
    }
    const next = nextChapter();
    if (!next) {
      s.running = false; save(s); status("Next chapter link not found. Collection paused; no chapter was skipped."); return;
    }
    if (s.visited.includes(next)) {
      s.running = false; save(s); status("Next link loops to an already collected chapter. Paused safely."); return;
    }
    status(`Collected ${s.chapters.length}/${s.target}. Opening next chapter…`);
    await sleep(700);
    location.href = next;
  }

  function downloadTxt(status) {
    const s = state();
    if (!s.chapters?.length) { status("No chapters collected yet."); return; }
    const output = s.chapters.map((c,i) => `${c.title}\\n\\n${c.text}`).join("\\n\\n==============================\\n\\n");
    const blob = new Blob([output], {type:"text/plain;charset=utf-8"});
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url; a.download = "novel-hindi-chapters.txt";
    document.body.appendChild(a); a.click(); a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 3000);
    status(`TXT saved: ${s.chapters.length} chapters.`);
  }

  panel();
  const s = state();
  if (s.running) {
    const status = t => { const n=document.querySelector("#wtr-status"); if(n) n.textContent=t; };
    processPage(status);
  }
})();
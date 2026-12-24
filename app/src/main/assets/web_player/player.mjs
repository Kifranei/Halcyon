import { LyricTimeline, sweepFractions, ActiveVocalSweepScheduler } from "./lyric-timeline.mjs";

const list = document.querySelector('#list');
const search = document.querySelector('#search');
const sortSelect = document.querySelector('#sortSelect');
const indexBar = document.querySelector('#indexBar');
const indexBubble = document.querySelector('#indexBubble');
const refresh = document.querySelector('#refresh');
const fileInput = document.querySelector('#file');
const status = document.querySelector('#status');
const audio = document.querySelector('#audio');
const ambient = document.querySelector('#ambient');
const miniPlayer = document.querySelector('#miniPlayer');
const miniCover = document.querySelector('#miniCover');
const miniMeta = document.querySelector('#miniMeta');
const miniTitle = document.querySelector('#miniTitle');
const miniArtist = document.querySelector('#miniArtist');
const miniPlay = document.querySelector('#miniPlay');
const miniTimeline = document.querySelector('#miniTimeline');
const miniProgress = document.querySelector('#miniProgress');
const miniTime = document.querySelector('#miniTime');
const playerPage = document.querySelector('#playerPage');
const backButton = document.querySelector('#backButton');
const pageRefresh = document.querySelector('#pageRefresh');
const pageCover = document.querySelector('#pageCover');
const pageTitle = document.querySelector('#pageTitle');
const pageArtist = document.querySelector('#pageArtist');
const pageAlbum = document.querySelector('#pageAlbum');
const pagePlay = document.querySelector('#pagePlay');
const previousButton = document.querySelector('#previousButton');
const nextButton = document.querySelector('#nextButton');
const pageSeek = document.querySelector('#pageSeek');
const pageCurrentTime = document.querySelector('#pageCurrentTime');
const pageDuration = document.querySelector('#pageDuration');
const lyricsHint = document.querySelector('#lyricsHint');
const lyricsViewport = document.querySelector('#lyricsViewport');
const lyricsList = document.querySelector('#lyricsList');

const PLACEHOLDER = 'data:image/svg+xml;charset=UTF-8,' + encodeURIComponent(
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 160 160"><rect width="160" height="160" fill="#292b38"/><circle cx="80" cy="70" r="32" fill="#52566b"/><path d="M50 118c8-24 52-24 60 0" fill="#52566b"/><circle cx="80" cy="70" r="13" fill="#292b38"/></svg>'
);

let rawSongs = [];
let songs = [];
let currentSong = null;
let currentIndex = -1;
let lyrics = [];
let activeLyricIndex = -1;
let lyricTimeline = new LyricTimeline([]);
let lyricFrame = null;
let frameMs = 0;
let lyricRows = [];
let sweepTracksByVocal = new Map();
const sweepScheduler = new ActiveVocalSweepScheduler();
let manualLyricsUntil = 0;
let measurePending = false;
let lyricRequestId = 0;
let searchTimer;
let verbatimAnimId = null;
let isDraggingIndex = false;
let hideBubbleTimer = null;
let scrollDebounceTimer = null;

const collator = new Intl.Collator('zh-CN', { numeric: true, sensitivity: 'base' });

function escapeHtml(value) {
  const element = document.createElement('span');
  element.textContent = value == null ? '' : String(value);
  return element.innerHTML;
}

function setImage(image, source) {
  image.onerror = () => {
    image.onerror = null;
    image.src = PLACEHOLDER;
    image.classList.add('is-fallback');
  };
  image.classList.remove('is-fallback');
  image.src = source || PLACEHOLDER;
}

function formatTime(milliseconds) {
  const totalSeconds = Math.max(0, Math.floor((Number(milliseconds) || 0) / 1000));
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = String(totalSeconds % 60).padStart(2, '0');
  return `${minutes}:${seconds}`;
}

function setStatus(message) { status.textContent = message; }

function getTitleSortWeight(song, desc = false) {
  const sec = (song.section || '#').toUpperCase();
  if (sec >= 'A' && sec <= 'Z') {
    const code = sec.charCodeAt(0);
    return desc ? (90 - code) : (code - 65);
  }
  return 100;
}

function applySortAndRender() {
  const sortMode = sortSelect.value;
  const listCopy = [...rawSongs];

  if (sortMode === 'title') {
    listCopy.sort((a, b) => {
      const wA = getTitleSortWeight(a, false);
      const wB = getTitleSortWeight(b, false);
      if (wA !== wB) return wA - wB;
      const keyA = a.sortKey || a.title || '';
      const keyB = b.sortKey || b.title || '';
      return collator.compare(keyA, keyB);
    });
  } else if (sortMode === 'title-desc') {
    listCopy.sort((a, b) => {
      const wA = getTitleSortWeight(a, true);
      const wB = getTitleSortWeight(b, true);
      if (wA !== wB) return wA - wB;
      const keyA = a.sortKey || a.title || '';
      const keyB = b.sortKey || b.title || '';
      return collator.compare(keyB, keyA);
    });
  } else if (sortMode === 'artist') {
    listCopy.sort((a, b) => collator.compare(a.artist || '', b.artist || '') || collator.compare(a.title || '', b.title || ''));
  } else if (sortMode === 'album') {
    listCopy.sort((a, b) => collator.compare(a.album || '', b.album || '') || collator.compare(a.title || '', b.title || ''));
  } else if (sortMode === 'duration-asc') {
    listCopy.sort((a, b) => (a.duration || 0) - (b.duration || 0));
  } else if (sortMode === 'duration-desc') {
    listCopy.sort((a, b) => (b.duration || 0) - (a.duration || 0));
  } else if (sortMode === 'date-desc') {
    listCopy.sort((a, b) => (b.dateAdded || 0) - (a.dateAdded || 0));
  }

  songs = listCopy;
  renderSongList();
}

function buildIndexBar() {
  const isDesc = sortSelect.value === 'title-desc';
  const baseLetters = ['A', 'B', 'C', 'D', 'E', 'F', 'G', 'H', 'I', 'J', 'K', 'L', 'M', 'N', 'O', 'P', 'Q', 'R', 'S', 'T', 'U', 'V', 'W', 'X', 'Y', 'Z'];
  const alphabet = isDesc ? [...baseLetters.reverse(), '#'] : [...baseLetters, '#'];
  const presentSections = new Set(songs.map(s => (s.section || '#').toUpperCase()));

  indexBar.replaceChildren();
  alphabet.forEach(letter => {
    const item = document.createElement('div');
    const available = presentSections.has(letter);
    item.className = 'index-item' + (available ? '' : ' is-disabled');
    item.dataset.section = letter;
    item.textContent = letter;
    item.setAttribute('role', 'button');
    item.setAttribute('aria-label', `快速定位 ${letter}`);
    indexBar.append(item);
  });
}

function showBubble(letter, clientY) {
  clearTimeout(hideBubbleTimer);
  indexBubble.textContent = letter;
  if (clientY != null) {
    const boundedY = Math.max(30, Math.min(window.innerHeight - 30, clientY));
    indexBubble.style.top = `${boundedY}px`;
  }
  indexBubble.classList.add('is-visible');
}

function hideBubble() {
  clearTimeout(hideBubbleTimer);
  hideBubbleTimer = setTimeout(() => {
    indexBubble.classList.remove('is-visible');
  }, 450);
}

function jumpToSection(letter, clientY) {
  if (!letter) return;
  showBubble(letter, clientY);
  const target = document.getElementById(`sec-${letter}`);
  if (target) {
    target.scrollIntoView({ behavior: 'smooth', block: 'start' });
    indexBar.querySelectorAll('.index-item').forEach(el => {
      el.classList.toggle('is-active', el.dataset.section === letter);
    });
  }
}

function handleIndexPointer(event) {
  const el = document.elementFromPoint(event.clientX, event.clientY);
  const item = el?.closest('.index-item');
  if (item && item.dataset.section) {
    jumpToSection(item.dataset.section, event.clientY);
  }
}

indexBar.addEventListener('pointerdown', event => {
  isDraggingIndex = true;
  indexBar.setPointerCapture(event.pointerId);
  handleIndexPointer(event);
});

indexBar.addEventListener('pointermove', event => {
  if (!isDraggingIndex) return;
  handleIndexPointer(event);
});

function onPointerEnd(event) {
  if (!isDraggingIndex) return;
  isDraggingIndex = false;
  try {
    indexBar.releasePointerCapture(event.pointerId);
  } catch (_) {}
  hideBubble();
}

indexBar.addEventListener('pointerup', onPointerEnd);
indexBar.addEventListener('pointercancel', onPointerEnd);

indexBar.addEventListener('pointerover', event => {
  if (isDraggingIndex) return;
  const item = event.target.closest('.index-item');
  if (item && item.dataset.section) {
    showBubble(item.dataset.section, event.clientY);
  }
});

indexBar.addEventListener('pointerleave', () => {
  if (!isDraggingIndex) hideBubble();
});

window.addEventListener('scroll', () => {
  if (isDraggingIndex) return;
  if (!sortSelect.value.startsWith('title')) return;
  if (scrollDebounceTimer) return;
  scrollDebounceTimer = requestAnimationFrame(() => {
    scrollDebounceTimer = null;
    const headers = list.querySelectorAll('.section-header');
    if (!headers.length) return;
    let currentSec = null;
    for (const h of headers) {
      const rect = h.getBoundingClientRect();
      if (rect.top <= 140) {
        currentSec = h.dataset.section;
      } else {
        break;
      }
    }
    if (!currentSec && headers.length > 0) {
      currentSec = headers[0].dataset.section;
    }
    if (currentSec) {
      indexBar.querySelectorAll('.index-item').forEach(item => {
        item.classList.toggle('is-active', item.dataset.section === currentSec);
      });
    }
  });
}, { passive: true });

function updateCurrentSongInList() {
  list.querySelectorAll('.song').forEach(item => {
    const idx = Number(item.dataset.index);
    const isCur = Boolean(currentSong && songs[idx] && songs[idx].id === currentSong.id);
    item.classList.toggle('is-current', isCur);
  });
}

function renderSongList() {
  const isTitleSort = sortSelect.value === 'title' || sortSelect.value === 'title-desc';
  let lastSection = null;
  const htmlParts = [];

  songs.forEach((song, index) => {
    if (isTitleSort) {
      const sec = (song.section || '#').toUpperCase();
      if (sec !== lastSection) {
        lastSection = sec;
        htmlParts.push(`
          <div class="section-header" id="sec-${escapeHtml(sec)}" data-section="${escapeHtml(sec)}">
            ${escapeHtml(sec)}
          </div>
        `);
      }
    }
    htmlParts.push(`
      <article class="song${currentSong && currentSong.id === song.id ? ' is-current' : ''}" data-index="${index}" tabindex="0" role="button" aria-label="播放 ${escapeHtml(song.title)}">
        <img loading="lazy" src="${escapeHtml(song.cover)}" alt="">
        <div class="meta">
          <div class="title">${escapeHtml(song.title)}</div>
          <div class="artist">${escapeHtml(song.artist)} · ${escapeHtml(song.album)}</div>
        </div>
      </article>
    `);
  });

  list.innerHTML = htmlParts.join('');

  list.querySelectorAll('img').forEach(image => {
    image.onerror = () => {
      image.onerror = null;
      image.src = PLACEHOLDER;
      image.classList.add('is-fallback');
    };
  });

  if (isTitleSort && songs.length > 0) {
    indexBar.classList.remove('is-hidden');
    document.body.classList.add('has-index-bar');
    buildIndexBar();
  } else {
    indexBar.classList.add('is-hidden');
    document.body.classList.remove('has-index-bar');
    indexBar.replaceChildren();
  }
}

async function loadSongs() {
  setStatus('正在读取曲库…');
  try {
    const response = await fetch('/api/songs?q=' + encodeURIComponent(search.value));
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    rawSongs = await response.json();
    applySortAndRender();
    setStatus(`找到 ${rawSongs.length} 首歌曲 · 仅限可信局域网使用`);
  } catch (error) {
    setStatus('无法读取曲库：' + error.message);
  }
}

function showPlayerPage(open) {
  playerPage.classList.toggle('is-open', open);
  playerPage.setAttribute('aria-hidden', String(!open));
  document.body.classList.toggle('player-open', open);
  if (open && activeLyricIndex >= 0) {
    setTimeout(() => {
      const activeEl = lyricsList.querySelector(`[data-index="${activeLyricIndex}"]`);
      if (activeEl) centerLyric(activeEl, 'auto');
    }, 50);
  }
}

function updateSongMeta() {
  const title = currentSong?.title || '选择一首歌曲';
  const artist = currentSong?.artist || 'Halcyon';
  miniTitle.textContent = title;
  miniArtist.textContent = artist;
  pageTitle.textContent = title;
  pageArtist.textContent = artist;
  pageAlbum.textContent = currentSong?.album || '';
  document.title = currentSong ? `${title} · Halcyon` : 'Halcyon Web Beta';
}

function centerLyric(element, behavior = 'smooth') {
  if (!element) return;
  const viewportRect = lyricsViewport.getBoundingClientRect();
  const elementRect = element.getBoundingClientRect();
  const targetTop = lyricsViewport.scrollTop + elementRect.top - viewportRect.top -
    (lyricsViewport.clientHeight - elementRect.height) / 2;
  const maximum = Math.max(0, lyricsViewport.scrollHeight - lyricsViewport.clientHeight);
  lyricsViewport.scrollTo({ top: Math.min(maximum, Math.max(0, targetTop)), behavior });
}

function updateVerbatimLyrics(nowMs = frameMs, illuminated = [], forceAll = false) {
  const vocalIndices = forceAll
    ? [...sweepTracksByVocal.keys()]
    : sweepScheduler.selectVocalsToUpdate(illuminated, nowMs);
  for (const vocalIndex of vocalIndices) {
    const tracks = sweepTracksByVocal.get(vocalIndex);
    if (!tracks) continue;
    for (const track of tracks) {
      const fractions = sweepFractions(track.from, track.until, nowMs, track.widths);
      fractions.forEach((fraction, i) => {
        if (fraction == null) return;
        const value = `${(fraction * 100).toFixed(2)}%`;
        if (track.glyphs[i].style.getPropertyValue('--progress') !== value)
          track.glyphs[i].style.setProperty('--progress', value);
      });
    }
  }
}

function measureLyrics() {
  measurePending = false;
  for (const tracks of sweepTracksByVocal.values()) {
    for (const track of tracks) {
      track.widths = track.glyphs.map(glyph => glyph.getBoundingClientRect().width);
    }
  }
  lyricFrame = null;
  updateActiveLyric(true);
}
function scheduleLyricMeasurement() {
  if (!measurePending) { measurePending = true; requestAnimationFrame(measureLyrics); }
}

function verbatimLoop() {
  const nowMs = (audio.currentTime || 0) * 1000;
  updateActiveLyric(false, nowMs);
  if (!audio.paused && !audio.ended) {
    verbatimAnimId = requestAnimationFrame(verbatimLoop);
  } else {
    verbatimAnimId = null;
  }
}

function startVerbatimLoop() {
  if (verbatimAnimId != null) return;
  verbatimAnimId = requestAnimationFrame(verbatimLoop);
}

function stopVerbatimLoop() {
  if (verbatimAnimId != null) {
    cancelAnimationFrame(verbatimAnimId);
    verbatimAnimId = null;
  }
}

function updateActiveLyric(forceScroll = false, nowMs = null) {
  frameMs = nowMs ?? (audio.currentTime || 0) * 1000;
  const next = lyricTimeline.frameAt(frameMs);
  if (next !== lyricFrame || forceScroll) {
    lyricFrame = next;
    activeLyricIndex = next.focus;
    const visual = new Set([...next.visual,...next.held]);
    lyricRows.forEach((row,i) => {
      row.classList.toggle('is-active',visual.has(i));
      row.classList.toggle('is-singing',next.singing.includes(i));
      row.classList.toggle('is-past',Number.isFinite(lyrics[i].endMs) && frameMs>=lyrics[i].endMs && !visual.has(i));
      row.classList.toggle('is-future',!visual.has(i) && (!Number.isFinite(lyrics[i].timeMs) || frameMs<lyrics[i].timeMs));
    });
    if (forceScroll || performance.now() >= manualLyricsUntil) {
      const required = [...new Set([...next.singing,...next.visual])].map(i=>lyricRows[i]).filter(Boolean);
      const viewport = lyricsViewport.getBoundingClientRect();
      const fits = required.every(row => { const r=row.getBoundingClientRect(); return r.top>=viewport.top && r.bottom<=viewport.bottom; });
      const target = lyricTimeline.focus(next.visual);
      if ((!fits || forceScroll) && lyricRows[target>=0?target:next.focus])
        centerLyric(lyricRows[target>=0?target:next.focus],forceScroll?'auto':'smooth');
    }
  }
  const illuminated = [...new Set([...next.visual, ...next.held])];
  updateVerbatimLyrics(frameMs, illuminated, forceScroll);
}

function appendTimedText(parent, text, parts, vocalIndex) {
  if (!Array.isArray(parts) || !parts.length) { parent.textContent = text || ''; return; }
  const segmenter = new Intl.Segmenter(undefined, { granularity: 'grapheme' });
  for (const part of parts) {
    const hasValidTiming = Number.isFinite(part.startMs) && Number.isFinite(part.endMs) && part.endMs >= part.startMs;
    const holder = document.createElement(part.ruby?.length ? 'ruby' : 'span');
    holder.className = 'lyric-unit';
    const base = document.createElement('span');
    const glyphs = [...segmenter.segment(part.text || '')].map(({ segment }) => {
      const glyph = document.createElement('span');
      glyph.textContent = segment;
      glyph.className = 'timed-glyph';
      if (hasValidTiming) glyph.classList.add('has-time');
      const rtl = /[\u0590-\u08ff]/u.test(segment);
      if (rtl) glyph.classList.add('is-rtl');
      base.append(glyph);
      return glyph;
    });
    holder.append(base);
    if (glyphs.length && hasValidTiming) {
      let bucket = sweepTracksByVocal.get(vocalIndex);
      if (!bucket) {
        bucket = [];
        sweepTracksByVocal.set(vocalIndex, bucket);
      }
      bucket.push({ from: part.startMs, until: part.endMs, glyphs, widths: glyphs.map(() => 1) });
    }
    if (Array.isArray(part.ruby) && part.ruby.length) {
      const reading = document.createElement('rt');
      appendTimedText(reading, part.ruby.map(r => r.text).join(''), part.ruby, vocalIndex);
      holder.append(reading);
    }
    parent.append(holder);
  }
}

function renderLyrics(payload) {
  lyrics = payload?.version===2 && Array.isArray(payload.lines)?payload.lines:[];
  const holdMs = Number.isFinite(payload?.holdMs) ? payload.holdMs : 800;
  lyricTimeline=new LyricTimeline(lyrics, 400, holdMs);
  lyricFrame=null;
  activeLyricIndex=-1;
  sweepTracksByVocal = new Map();
  sweepScheduler.reset();
  lyricRows=[];
  lyricsList.replaceChildren();
  if (!lyrics.length) {
    const empty=document.createElement('div'); empty.className='lyrics-empty'; empty.textContent='这首歌没有可用的同步歌词';
    lyricsList.append(empty); lyricsHint.textContent='暂无歌词'; return;
  }
  const fragment=document.createDocumentFragment();
  lyrics.forEach((line,index) => {
    const row=document.createElement('div'); row.className='lyric-line'+(line.role==='background'?' is-background':'');
    row.dataset.index=String(index); row.dataset.id=line.id;
    row.tabIndex=0; row.setAttribute('role','button'); row.setAttribute('aria-label',`跳转到歌词：${line.text || ''}`);
    row.setAttribute('aria-disabled',String(!Number.isFinite(line.timeMs)));
    const main=document.createElement('span'); main.className='lyric-main';
    appendTimedText(main, line.text, line.words, index); row.append(main);
    if (line.pronunciation) {
      const pronunciation=document.createElement('span'); pronunciation.className='lyric-pronunciation';
      appendTimedText(pronunciation, line.pronunciation.text, line.pronunciation.parts, index); row.append(pronunciation);
    }
    if (line.translation) {
      const translation=document.createElement('span'); translation.className='lyric-secondary';
      appendTimedText(translation, line.translation.text, line.translation.parts, index); row.append(translation);
    }
    const seek=()=>{
      if (!Number.isFinite(line.timeMs)) return;
      manualLyricsUntil=0; audio.currentTime=line.timeMs/1000; updatePlaybackUi(); updateActiveLyric(true);
    };
    row.addEventListener('click',seek);
    row.addEventListener('keydown',event=>{if(event.key==='Enter'||event.key===' '){event.preventDefault();seek();}});
    lyricRows.push(row); fragment.append(row);
  });
  lyricsList.append(fragment);
  lyricsHint.textContent=lyrics.some(l=>l.words?.some(w=>w.startMs!=null))?'逐字歌词':'同步歌词';
  scheduleLyricMeasurement();
  updateActiveLyric(true);
}

async function loadLyrics(song) {
  const requestId = ++lyricRequestId;
  lyrics=[]; lyricRows=[]; sweepTracksByVocal=new Map(); sweepScheduler.reset(); lyricTimeline=new LyricTimeline([]); lyricFrame=null;
  lyricsHint.textContent = '正在加载';
  lyricsList.replaceChildren();
  const loading = document.createElement('div');
  loading.className = 'lyrics-empty';
  loading.textContent = '正在加载歌词…';
  lyricsList.append(loading);
  try {
    const response = await fetch(`/api/lyrics/${encodeURIComponent(song.id)}?v=2`);
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    const loaded = await response.json();
    if (requestId !== lyricRequestId || currentSong?.id !== song.id) return;
    renderLyrics(loaded);
  } catch (error) {
    if (requestId !== lyricRequestId || currentSong?.id !== song.id) return;
    lyrics = [];
    lyricsHint.textContent = '歌词不可用';
    lyricsList.replaceChildren();
    const failed = document.createElement('div');
    failed.className = 'lyrics-empty';
    failed.textContent = '歌词加载失败：' + error.message;
    lyricsList.append(failed);
  }
}

async function selectSong(song, index) {
  currentSong = song;
  currentIndex = index;
  updateSongMeta();
  setImage(miniCover, song.cover);
  setImage(pageCover, song.cover);
  ambient.style.backgroundImage = `url("${song.cover}")`;
  document.body.classList.add('has-song');
  updateCurrentSongInList();
  showPlayerPage(true);
  audio.src = song.stream;
  audio.load();
  loadLyrics(song);
  try {
    await audio.play();
  } catch (_) {
    updatePlaybackUi();
  }
}

const PLAY_ICON_SVG = '<svg viewBox="0 0 24 24" width="24" height="24" fill="currentColor"><path d="M8 5v14l11-7z"/></svg>';
const PAUSE_ICON_SVG = '<svg viewBox="0 0 24 24" width="24" height="24" fill="currentColor"><path d="M6 19h4V5H6v14zm8-14v14h4V5h-4z"/></svg>';
const MINI_PLAY_ICON_SVG = '<svg viewBox="0 0 24 24" width="22" height="22" fill="currentColor"><path d="M8 5v14l11-7z"/></svg>';
const MINI_PAUSE_ICON_SVG = '<svg viewBox="0 0 24 24" width="22" height="22" fill="currentColor"><path d="M6 19h4V5H6v14zm8-14v14h4V5h-4z"/></svg>';

function updatePlaybackUi() {
  const playing = !audio.paused && Boolean(audio.src);
  miniPlay.innerHTML = playing ? MINI_PAUSE_ICON_SVG : MINI_PLAY_ICON_SVG;
  pagePlay.innerHTML = playing ? PAUSE_ICON_SVG : PLAY_ICON_SVG;
  miniPlay.setAttribute('aria-label', playing ? '暂停' : '播放');
  pagePlay.setAttribute('aria-label', playing ? '暂停' : '播放');
  const duration = Number.isFinite(audio.duration) ? audio.duration : 0;
  const current = Number.isFinite(audio.currentTime) ? audio.currentTime : 0;
  const ratio = duration > 0 ? Math.min(1, Math.max(0, current / duration)) : 0;
  pageSeek.value = String(Math.round(ratio * 1000));
  miniProgress.style.width = `${ratio * 100}%`;
  const currentText = formatTime(current * 1000);
  const durationText = formatTime(duration * 1000);
  pageCurrentTime.textContent = currentText;
  pageDuration.textContent = durationText;
  miniTime.textContent = `${currentText} / ${durationText}`;
}

function togglePlayback() {
  if (!currentSong) return;
  if (audio.paused) audio.play().catch(() => updatePlaybackUi());
  else audio.pause();
}

function seekTo(clientX) {
  if (!Number.isFinite(audio.duration) || audio.duration <= 0) return;
  const rect = miniTimeline.getBoundingClientRect();
  const ratio = Math.min(1, Math.max(0, (clientX - rect.left) / rect.width));
  audio.currentTime = ratio * audio.duration;
  updatePlaybackUi();
  updateActiveLyric(true);
  updateVerbatimLyrics();
}

function playRelative(offset) {
  if (!songs.length) return;
  const cur = currentSong ? songs.findIndex(s => s.id === currentSong.id) : -1;
  const nextIndex = cur === -1 ? 0 : (cur + offset + songs.length) % songs.length;
  selectSong(songs[nextIndex], nextIndex);
}

list.addEventListener('click', event => {
  const row = event.target.closest('.song');
  if (!row) return;
  const index = Number(row.dataset.index);
  if (songs[index]) selectSong(songs[index], index);
});
list.addEventListener('keydown', event => {
  if (event.key !== 'Enter' && event.key !== ' ') return;
  const row = event.target.closest('.song');
  if (!row) return;
  event.preventDefault();
  const index = Number(row.dataset.index);
  if (songs[index]) selectSong(songs[index], index);
});
search.addEventListener('input', () => {
  clearTimeout(searchTimer);
  searchTimer = setTimeout(loadSongs, 220);
});
sortSelect.addEventListener('change', applySortAndRender);
refresh.addEventListener('click', loadSongs);
backButton.addEventListener('click', () => showPlayerPage(false));
pageRefresh.addEventListener('click', () => currentSong && loadLyrics(currentSong));
miniPlay.addEventListener('click', event => { event.stopPropagation(); togglePlayback(); });
pagePlay.addEventListener('click', togglePlayback);
previousButton.addEventListener('click', () => playRelative(-1));
nextButton.addEventListener('click', () => playRelative(1));
miniMeta.addEventListener('click', () => currentSong && showPlayerPage(true));
miniCover.addEventListener('click', () => currentSong && showPlayerPage(true));
miniTimeline.addEventListener('click', event => seekTo(event.clientX));
miniTimeline.addEventListener('keydown', event => {
  if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
    event.preventDefault();
    audio.currentTime = Math.max(0, (audio.currentTime || 0) + (event.key === 'ArrowLeft' ? -5 : 5));
    updatePlaybackUi();
    updateActiveLyric(true);
    updateVerbatimLyrics();
  }
});
pageSeek.addEventListener('input', () => {
  if (!Number.isFinite(audio.duration) || audio.duration <= 0) return;
  audio.currentTime = (Number(pageSeek.value) / 1000) * audio.duration;
  updatePlaybackUi();
  updateActiveLyric(true);
  updateVerbatimLyrics();
});
audio.addEventListener('play', () => {
  updatePlaybackUi();
  startVerbatimLoop();
});
audio.addEventListener('pause', () => {
  updatePlaybackUi();
  stopVerbatimLoop();
});
audio.addEventListener('loadedmetadata', updatePlaybackUi);
audio.addEventListener('timeupdate', () => {
  updatePlaybackUi();
  if (audio.paused) {
    updateActiveLyric();
    updateVerbatimLyrics();
  }
});
audio.addEventListener('seeked', () => {
  updatePlaybackUi();
  updateActiveLyric(true);
  updateVerbatimLyrics();
});
audio.addEventListener('ended', () => {
  updatePlaybackUi();
  stopVerbatimLoop();
  playRelative(1);
});
fileInput.addEventListener('change', async event => {
  for (const file of event.target.files) {
    setStatus(`正在上传 ${file.name}…`);
    const response = await fetch('/api/upload?name=' + encodeURIComponent(file.name), {
      method: 'PUT',
      headers: { 'Content-Type': file.type || 'application/octet-stream' },
      body: file
    });
    if (!response.ok) {
      setStatus(`上传失败：${file.name}`);
      event.target.value = '';
      return;
    }
  }
  setStatus('上传完成；系统媒体库更新后即可在 Halcyon 中扫描到。');
  event.target.value = '';
});
document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && playerPage.classList.contains('is-open')) showPlayerPage(false);
  if (event.code === 'Space' && !event.defaultPrevented && event.target.tagName !== 'INPUT' && event.target.tagName !== 'BUTTON') {
    event.preventDefault();
    togglePlayback();
  }
});

setImage(miniCover, '');
setImage(pageCover, '');
updatePlaybackUi();
loadSongs();

lyricsViewport.addEventListener('wheel',()=>{manualLyricsUntil=performance.now()+2000;},{passive:true});
lyricsViewport.addEventListener('touchmove',()=>{manualLyricsUntil=performance.now()+2000;},{passive:true});
new ResizeObserver(scheduleLyricMeasurement).observe(lyricsViewport);
document.fonts.ready.then(scheduleLyricMeasurement);
document.fonts.addEventListener('loadingdone',scheduleLyricMeasurement);

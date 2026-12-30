// Instagram-Style Direct Messaging Modals & Live Chat UI (v1.43.275)

import { localizedText } from './constants.js';
import { svgIcon } from './icons.js';
import { getStoredUid, trackFeature } from './analytics.js';
import { getGifPresets, isSafeExternalGifUrl, isSafeGifDataUrl } from './gif-library.js';
import {
  escHtml,
  safeImgSrc,
  sanitizeErrorMessage,
  validateUploadedVideoFile
} from './security.js';
import {
  blockUser,
  fetchFollowList,
  isValidUsername,
  loadLocalProfile,
  searchProfiles,
  unblockUser
} from './social.js';
import { openZoomablePhotoLightbox } from './photo-lightbox.js';
import {
  BORROW_STATUS,
  cancelBorrowRequest,
  fetchBorrowRequestsByIds,
  formatBorrowDurationLabel,
  formatBorrowStatusLabel,
  getCachedBorrowRequest,
  markBorrowReturned,
  parseBorrowRequestCaption,
  parseBorrowResponseCaption,
  respondToBorrowRequest
} from './borrow-service.js';
import {
  avatarCircleHtml,
  bindLongPressElement,
  openAvatarZoomModal,
  requireUsernameOrPrompt
} from './profile-ui.js';
import {
  buildDmPinPreviewText,
  canEditDmMessage,
  canPinDmMessage,
  canReactToMessage,
  convPartnerLastRead,
  convHasUnread,
  DM_DOUBLE_TAP_EMOJI,
  DM_EXTENDED_REACTIONS,
  DM_QUICK_REACTIONS,
  dmEditRemainingMinutes,
  applyOptimisticReaction,
  createReactionMutationTracker,
  deleteReaction,
  editDmMessage,
  fetchDmPins,
  fetchMessages,
  fetchMyConversations,
  fetchPairBlockStatus,
  fetchPartnerActivityState,
  fetchReactions,
  fetchUserPresence,
  filterActiveDmPins,
  formatDmConversationPreview,
  getOrCreateConversation,
  isConversationMuted,
  DM_MAX_REQUEST_MESSAGES,
  isConvRequestLocked,
  remainingRequestMessages,
  loadDmAudioBlob,
  loadDmVideoBlobUrl,
  markConversationRead,
  mergeServerReactions,
  pinDmMessage,
  preparePhotoDataUrlForDm,
  refreshConversation,
  rollbackOptimisticReaction,
  sendMessage,
  setChatActivityState,
  setConversationMuted,
  softDeleteDmMessage,
  summarizeMessageReactions,
  unpinDmMessage,
  updateMessageRequestStatus,
  upsertReaction
} from './dm-service.js';
import {
  ensureCommunityGuidelinesConsent,
  openReportModal
} from './safety-ui.js';
import {
  formatPinRemainingLabel,
  MAX_DM_ACTIVE_PINS,
  openPinDurationPickerModal
} from './pin-ui.js';

function fmtDmRel(ms) {
  if (!ms) return '';
  const diff = Math.max(0, Math.floor((Date.now() - Number(ms)) / 1000));
  if (diff < 60) return 'az önce';
  if (diff < 3600) return `${Math.floor(diff / 60)} dk`;
  if (diff < 86400) return `${Math.floor(diff / 3600)} sa`;
  return new Date(Number(ms)).toLocaleDateString('tr-TR', { day: 'numeric', month: 'short' });
}

function fmtClockHHMM(ms) {
  if (!ms) return '';
  const d = new Date(Number(ms));
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

function fmtVoiceTime(seconds) {
  const whole = Math.max(0, Math.floor(seconds || 0));
  return `${Math.floor(whole / 60)}:${String(whole % 60).padStart(2, '0')}`;
}

// AAC/MP4 is shared by both clients. Use PCM WAV when the browser can only record Opus.
async function prepareDmRecording(blob) {
  const bytes = await blob.arrayBuffer();
  if (blob.type.split(';')[0] === 'audio/mp4') {
    const data = new Uint8Array(bytes);
    // An MP4 container can also carry Opus. Check for the AAC sample entry before sending it.
    if (data.some((byte, i) => byte === 0x6d && data[i + 1] === 0x70 && data[i + 2] === 0x34 && data[i + 3] === 0x61)) {
      return blob;
    }
  }
  const sampleRate = 16000;
  const decoder = new OfflineAudioContext(1, 1, sampleRate);
  const decoded = await decoder.decodeAudioData(bytes);
  const length = Math.min(decoded.length, sampleRate * 35);
  if (length === 0) throw new Error('Ses verisi boş');
  const wav = new DataView(new ArrayBuffer(44 + length * 2));
  const tag = (offset, text) => {
    for (let i = 0; i < text.length; i += 1) wav.setUint8(offset + i, text.charCodeAt(i));
  };
  tag(0, 'RIFF');
  wav.setUint32(4, wav.byteLength - 8, true);
  tag(8, 'WAVE');
  tag(12, 'fmt ');
  wav.setUint32(16, 16, true);
  wav.setUint16(20, 1, true);
  wav.setUint16(22, 1, true);
  wav.setUint32(24, sampleRate, true);
  wav.setUint32(28, sampleRate * 2, true);
  wav.setUint16(32, 2, true);
  wav.setUint16(34, 16, true);
  tag(36, 'data');
  wav.setUint32(40, length * 2, true);
  const samples = decoded.getChannelData(0);
  for (let i = 0; i < length; i += 1) {
    const sample = Math.max(-1, Math.min(1, samples[i]));
    wav.setInt16(44 + i * 2, sample < 0 ? sample * 32768 : sample * 32767, true);
  }
  return new Blob([wav.buffer], { type: 'audio/wav' });
}

function openDmPhotoPreview(openModal, src, messageId, lang, trigger) {
  const safeSrc = safeImgSrc(src || '');
  if (!safeSrc) return;
  const extension = ({ png: 'png', webp: 'webp', gif: 'gif' })[/^data:image\/([^;]+)/.exec(safeSrc)?.[1]] || 'jpg';
  const download = localizedText(lang, 'İndir', 'Download');
  const closeLabel = localizedText(lang, 'Kapat', 'Close');
  openModal({
    title: '',
    fullscreen: true,
    hideCloseX: true,
    panelClass: 'dm-photo-modal',
    headerRightHtml: `
      <a class="btn-icon-ghost" href="${escHtml(safeSrc)}" download="dolabim-${escHtml(messageId)}.${extension}" aria-label="${download}">${svgIcon('download', 24)}</a>
      <button type="button" class="btn-icon-ghost" data-dm-photo-close aria-label="${closeLabel}">${svgIcon('close', 24)}</button>`,
    bodyHtml: `<div class="dm-photo-stage"><img src="${escHtml(safeSrc)}" alt="${localizedText(lang, 'Fotoğraf', 'Photo')}" draggable="false"></div>`,
    onClose: () => { if (trigger.isConnected) trigger.focus(); },
    onMount: (close, modal) => {
      const closeButton = modal.querySelector('[data-dm-photo-close]');
      closeButton.addEventListener('click', close);
      closeButton.focus();
      modal.addEventListener('keydown', (event) => { if (event.key === 'Escape') close(); });
      const stage = modal.querySelector('.dm-photo-stage');
      const image = stage.querySelector('img');
      const pointers = new Map();
      let zoom = 1;
      let x = 0;
      let y = 0;
      let lastTap = 0;
      let tapStart = null;
      const update = (next) => {
        zoom = Math.min(4, Math.max(1, next));
        const maxX = stage.clientWidth * (zoom - 1) / 2;
        const maxY = stage.clientHeight * (zoom - 1) / 2;
        x = Math.max(-maxX, Math.min(maxX, x));
        y = Math.max(-maxY, Math.min(maxY, y));
        image.style.transform = `translate(${x}px, ${y}px) scale(${zoom})`;
        stage.classList.toggle('zoomed', zoom > 1);
      };
      const pinchDistance = () => {
        const [first, second] = pointers.values();
        return Math.hypot(first.x - second.x, first.y - second.y);
      };
      stage.addEventListener('pointerdown', (event) => {
        if (event.button !== 0) return;
        stage.setPointerCapture(event.pointerId);
        const point = { x: event.clientX, y: event.clientY };
        pointers.set(event.pointerId, point);
        tapStart = pointers.size === 1 ? point : null;
      });
      stage.addEventListener('pointermove', (event) => {
        const previous = pointers.get(event.pointerId);
        if (!previous) return;
        const pinching = pointers.size === 2;
        const distance = pinching ? pinchDistance() : 0;
        const point = { x: event.clientX, y: event.clientY };
        pointers.set(event.pointerId, point);
        if (tapStart && Math.hypot(point.x - tapStart.x, point.y - tapStart.y) > 10) tapStart = null;
        if (pinching && distance > 0) {
          x += (point.x - previous.x) / 2;
          y += (point.y - previous.y) / 2;
          update(zoom * pinchDistance() / distance);
        } else if (pointers.size === 1 && zoom > 1) {
          x += point.x - previous.x;
          y += point.y - previous.y;
          update(zoom);
        }
      });
      stage.addEventListener('pointerup', (event) => {
        pointers.delete(event.pointerId);
        if (tapStart) {
          const now = performance.now();
          if (lastTap && now - lastTap < 320) {
            x = y = 0;
            update(zoom > 1 ? 1 : 2);
            lastTap = 0;
          } else {
            lastTap = now;
          }
        }
        tapStart = null;
      });
      stage.addEventListener('lostpointercapture', (event) => { pointers.delete(event.pointerId); });
      stage.addEventListener('wheel', (event) => {
        event.preventDefault();
        update(zoom * Math.exp(-event.deltaY * 0.002));
      }, { passive: false });
    }
  });
}

export function openDmInboxModal(ctx) {
  const {
    openModal,
    showToast,
    lang = 'TR',
    S,
    appState,
    photoMap,
    pickFilesFromInput,
    onOpenPublicProfile,
    onOpenSinglePost,
    onProfileUpdated,
    onUnreadChanged
  } = ctx;
  trackFeature('dm_inbox_open');
  const st = S();
  let myUid = getStoredUid();
  let activeTab = 'messages';
  let threads = [];
  let followingList = [];
  let searchQ = '';
  let searchResults = [];
  let searchTimer = null;
  let searchSeq = 0;

  openModal({
    title: localizedText(lang, 'Sohbet', 'Messages'),
    headerLeftHtml: `<button type="button" class="btn-icon-ghost" id="dmInboxBackBtn" aria-label="${escHtml(st.close)}">${svgIcon('arrowBack', 20)}</button>`,
    centerTitle: true,
    hideCloseX: true,
    fullscreen: true,
    onClose: () => {
      clearTimeout(searchTimer);
      searchSeq += 1;
    },
    bodyHtml: `
      <div class="dm-inbox-tabs" id="dmInboxTabs">
        <button type="button" class="seg-btn active" data-dmtab="messages">${localizedText(lang, 'Mesajlar (0)', 'Messages (0)')}</button>
        <button type="button" class="seg-btn" data-dmtab="requests">${localizedText(lang, 'İstekler', 'Requests')}</button>
      </div>
      <div style="position:relative;">
        <input type="text" class="input-field" id="dmInboxSearchInput" placeholder="${localizedText(lang, 'Yeni sohbet için @kullanıcı ara...', 'Search @username to start chat...')}" />
      </div>
      <div id="dmInboxMount" style="display:flex; flex-direction:column; gap:8px;">
        <div class="card muted-note" style="text-align:center; padding:26px;">${localizedText(lang, 'Sohbetler yükleniyor...', 'Loading chats...')}</div>
      </div>
    `,
    footerHtml: '',
    onMount: (close, modalEl) => {
      modalEl.querySelector('#dmInboxBackBtn')?.addEventListener('click', close);
      const mount = modalEl.querySelector('#dmInboxMount');
      const searchInput = modalEl.querySelector('#dmInboxSearchInput');
      const msgTabBtn = modalEl.querySelector('[data-dmtab="messages"]');
      const reqTabBtn = modalEl.querySelector('[data-dmtab="requests"]');

      const launchChat = async (partnerUid) => {
        const ok = await requireUsernameOrPrompt(
          { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
          localizedText(lang, 'Sohbet başlatmak için önce kullanıcı adı oluşturmalısın.', 'Create a username to start chatting.')
        );
        if (!ok) return;
        close();
        openDmChatModal({ ...ctx, partnerUid });
      };

      const renderList = () => {
        const msgThreads = threads.filter((t) => t.conversation.status === 'accepted');
        const reqThreads = threads.filter((t) => t.conversation.status === 'request');
        const inReqCnt = reqThreads.filter((t) => t.conversation.recipientUid === myUid).length;
        if (msgTabBtn) msgTabBtn.textContent = localizedText(lang, `Mesajlar (${msgThreads.length})`, `Messages (${msgThreads.length})`);
        if (reqTabBtn) reqTabBtn.textContent = inReqCnt > 0 ? localizedText(lang, `İstekler (${inReqCnt})`, `Requests (${inReqCnt})`) : localizedText(lang, 'İstekler', 'Requests');

        if (searchQ.trim().length >= 2) {
          mount.innerHTML = searchResults.length === 0
            ? `<div class="card muted-note" style="text-align:center; padding:20px;">${localizedText(lang, 'Eşleşen kullanıcı bulunamadı.', 'No matching users.')}</div>`
            : searchResults.map((u) => `
              <div class="card dm-thread-row" data-dm-start="${escHtml(u.uid)}">
                ${avatarCircleHtml(u.avatarBase64, u.username || u.displayName, 42)}
                <div style="flex:1; min-width:0;">
                  <strong style="font-size:14px; display:block;">${escHtml(u.displayName || `@${u.username}`)}</strong>
                  ${u.username ? `<span class="accent-note" style="font-size:12px;">@${escHtml(u.username)}</span>` : ''}
                </div>
                <span class="accent-note" style="font-size:12px; font-weight:700;">${localizedText(lang, 'Mesaj', 'Chat')}</span>
              </div>
            `).join('');
        } else {
          const shown = activeTab === 'messages' ? msgThreads : reqThreads;
          const followingStripHtml = (activeTab === 'messages' && followingList.length)
            ? `
              <div style="display:flex; flex-direction:column; gap:6px; margin-bottom:4px;">
                <span class="muted-note" style="font-size:11.5px; font-weight:700;">${localizedText(lang, 'Takip Ettiklerin', 'Following')}</span>
                <div style="display:flex; gap:12px; overflow-x:auto; padding-bottom:4px;">
                  ${followingList.map((fu) => `
                    <button type="button" data-dm-start="${escHtml(fu.uid)}" style="background:none; border:none; padding:0; cursor:pointer; width:60px; display:flex; flex-direction:column; align-items:center; gap:4px; color:var(--ink); flex-shrink:0;">
                      ${avatarCircleHtml(fu.avatarBase64, fu.username || fu.displayName, 46)}
                      <span style="font-size:11px; max-width:58px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap;">${escHtml(fu.displayName || fu.username || 'Üye')}</span>
                    </button>
                  `).join('')}
                </div>
              </div>
            ` : '';

          const rowsHtml = shown.length === 0
            ? `<div class="card" style="text-align:center; padding:24px; display:flex; flex-direction:column; gap:6px;">
                <strong>${activeTab === 'messages' ? localizedText(lang, 'Henüz mesajın yok', 'No messages yet') : localizedText(lang, 'Bekleyen mesaj isteği yok', 'No message requests')}</strong>
                <span class="muted-note" style="font-size:12px;">${activeTab === 'messages'
                  ? localizedText(lang, 'Takip ettiklerinle sohbet başlatabilir veya yukarıdan @kullanıcı arayabilirsin.', 'Tap someone you follow or search @username above.')
                  : localizedText(lang, 'Takip etmediğin kullanıcıların mesaj istekleri burada görünür.', 'Message requests from non-followers appear here.')}</span>
              </div>`
            : shown.map((t) => {
                const c = t.conversation;
                const p = t.partner;
                const name = p.displayName || (p.username ? `@${p.username}` : 'Kullanıcı');
                const preview = formatDmConversationPreview(c, myUid, lang);
                return `
                  <div class="card dm-thread-row" data-dm-start="${escHtml(p.uid)}" style="${t.isUnread ? 'border-color:var(--accent); background:var(--secondary);' : ''}">
                    <div class="dm-avatar-wrap">
                      ${avatarCircleHtml(p.avatarBase64, name, 46)}
                      ${t.partnerPresence?.effectiveOnline && !t.isBlockedByMe && !t.hasBlockedMe ? '<span class="dm-online-dot"></span>' : ''}
                    </div>
                    <div style="flex:1; min-width:0;">
                      <div style="display:flex; align-items:center; gap:5px;">
                        <strong style="font-size:14px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${escHtml(name)}</strong>
                        ${t.isMuted ? `<span style="color:var(--ink-muted); display:inline-flex;">${svgIcon('volumeOff', 14)}</span>` : ''}
                      </div>
                      <div class="muted-note" style="font-size:12px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; ${c.lastMessageType === 'deleted' ? 'font-style:italic;' : ''}">${escHtml(preview)}</div>
                    </div>
                    <div style="display:flex; flex-direction:column; align-items:flex-end; gap:4px;">
                      ${c.lastMessageAtMs ? `<span class="muted-note" style="font-size:10.5px;">${escHtml(fmtDmRel(c.lastMessageAtMs))}</span>` : ''}
                      ${t.isUnread ? '<span class="dm-unread-pill" style="min-width:10px; width:10px; height:10px; padding:0;"></span>' : ''}
                    </div>
                  </div>
                `;
              }).join('');
          mount.innerHTML = `${followingStripHtml}${rowsHtml}`;
        }

        mount.querySelectorAll('[data-dm-start]').forEach((el) => {
          el.addEventListener('click', () => launchChat(el.dataset.dmStart));
        });
      };

      modalEl.querySelectorAll('[data-dmtab]').forEach((b) => b.addEventListener('click', () => {
        activeTab = b.dataset.dmtab;
        modalEl.querySelectorAll('[data-dmtab]').forEach((x) => x.classList.toggle('active', x.dataset.dmtab === activeTab));
        renderList();
      }));

      searchInput?.addEventListener('input', () => {
        searchQ = searchInput.value || '';
        clearTimeout(searchTimer);
        if (searchQ.trim().length < 2) {
          searchSeq += 1;
          searchResults = [];
          renderList();
          return;
        }
        const seq = ++searchSeq;
        const q = searchQ.trim();
        searchTimer = setTimeout(async () => {
          const found = await searchProfiles(q).catch(() => []);
          if (seq !== searchSeq || !modalEl.isConnected) return;
          searchResults = found.filter((u) => u.uid !== myUid);
          renderList();
        }, 250);
      });

      Promise.allSettled([
        fetchMyConversations(),
        myUid ? fetchFollowList(myUid, false) : Promise.resolve([])
      ]).then(([inbox, following]) => {
        if (following.status === 'fulfilled') followingList = following.value;
        if (inbox.status === 'fulfilled') threads = inbox.value;
        renderList();
        const failure = [inbox, following].find((result) => result.status === 'rejected');
        if (failure) {
          const message = document.createElement('p');
          message.setAttribute('role', 'alert');
          message.textContent = sanitizeErrorMessage(failure.reason);
          if (inbox.status === 'rejected') mount.replaceChildren(message);
          else mount.append(message);
        } else onUnreadChanged?.();
      });
    }
  });
}

export function openDmChatModal(ctx) {
  const {
    partnerUid,
    openModal,
    showToast,
    lang = 'TR',
    S,
    appState,
    photoMap,
    pickFilesFromInput,
    onOpenPublicProfile,
    onOpenSinglePost,
    onProfileUpdated,
    onUnreadChanged
  } = ctx;
  const st = S();
  let myUid = getStoredUid();
  let conv = null;
  let partner = null;
  let presence = { effectiveOnline: false, lastOnlineAtMs: 0 };
  let partnerActivity = 'idle';
  let isBlockedByMe = false;
  let hasBlockedMe = false;
  let isMuted = isConversationMuted(partnerUid);
  let messages = [];
  let reactionsByMsgId = new Map();
  const reactionTracker = createReactionMutationTracker();
  let pollCycleCount = 0;
  const activeTapTimers = new Set();
  let activeOverlayEl = null;
  let activeOverlayMsgId = null;
  let sending = false;
  let showGifs = false;
  let expandedTimeId = null;
  let pollTimer = null;
  let polling = false;
  let typingTimer = null;
  let mediaRec = null;
  let recChunks = [];
  let recTimer = null;
  let recSeconds = 0;
  let recordingStartedAt = 0;
  let recStream = null;
  let isRecording = false;
  let requestingMic = false;
  let closed = false;
  let playback = null;
  let cleanup = () => {};
  const speedMap = new Map();
  let dmPins = [];
  let pinClockMs = Date.now();
  let bannerPinIndex = 0;
  let highlightedPinMsgId = '';
  let highlightPinTimer = 0;
  let pinTickerId = 0;
  let pinMutationBusy = false;
  let unpinningMsgId = '';
  let activePinSheetEl = null;

  openModal({
    title: '',
    hideCloseX: true,
    fullscreen: true,
    panelClass: 'dm-chat-modal',
    headerLeftHtml: `
      <div style="display:flex; align-items:center; gap:8px; min-width:0; flex:1;">
        <button type="button" class="btn-icon-ghost" id="dmChatBackBtn" aria-label="${escHtml(st.close)}">${svgIcon('arrowBack', 20)}</button>
        <div id="dmHeaderPartnerWrap" style="display:flex; align-items:center; gap:8px; min-width:0; flex:1; cursor:pointer;"></div>
      </div>
    `,
    headerRightHtml: `
      <div style="display:flex; align-items:center; gap:2px; position:relative;">
        <button type="button" class="btn-icon-ghost" id="dmMuteBtn" title="Bildirimler">${svgIcon(isMuted ? 'volumeOff' : 'volumeUp', 20)}</button>
        <button type="button" class="btn-icon-ghost" id="dmChatMoreBtn" title="Menü">${svgIcon('moreVert', 20)}</button>
        <div class="post-dropdown-menu hidden" id="dmChatDropdown">
          <button type="button" class="post-dropdown-item" id="dmActViewProfile">${svgIcon('person', 15)} ${localizedText(lang, 'Profili Gör', 'View Profile')}</button>
          <button type="button" class="post-dropdown-item" id="dmActToggleMute">${svgIcon(isMuted ? 'volumeUp' : 'volumeOff', 15)} ${isMuted ? localizedText(lang, 'Sesi Aç', 'Unmute') : localizedText(lang, 'Sessize Al', 'Mute')}</button>
          <button type="button" class="post-dropdown-item danger" id="dmActToggleBlock">${svgIcon('block', 15)} <span id="dmActBlockTxt">${localizedText(lang, 'Engelle', 'Block')}</span></button>
        </div>
      </div>
    `,
    bodyHtml: `
      <div class="dm-chat-shell" id="dmChatShell">
        <div id="dmPinnedBannerWrap"></div>
        <div id="dmBannerWrap"></div>
        <div class="dm-messages-scroll" id="dmMessagesScroll">
          <div class="card muted-note" style="text-align:center; padding:24px;">${localizedText(lang, 'Mesajlar yükleniyor...', 'Loading chat...')}</div>
        </div>
        <div id="dmGifDrawerMount"></div>
        <div id="dmComposerMount"></div>
      </div>
    `,
    footerHtml: '',
    onClose: () => cleanup(),
    onMount: (close, modalEl) => {
      const borrowReqMap = new Map();
      const busyBorrowIds = new Set();
      const borrowFingerprint = () => [...borrowReqMap.entries()]
        .sort(([a], [b]) => a.localeCompare(b))
        .map(([k, v]) => `${k}:${v.status}:${v.updatedAtMs}`)
        .join('|');
      let onBorrowUpdated = null;

      cleanup = () => {
        closed = true;
        if (onBorrowUpdated) window.removeEventListener('dolabim-borrow-updated', onBorrowUpdated);
        if (pollTimer) clearInterval(pollTimer);
        if (pinTickerId) clearInterval(pinTickerId);
        if (highlightPinTimer) clearTimeout(highlightPinTimer);
        if (typingTimer) clearTimeout(typingTimer);
        if (recTimer) clearInterval(recTimer);
        for (const t of activeTapTimers) clearTimeout(t);
        activeTapTimers.clear();
        if (activeOverlayEl) { activeOverlayEl.remove(); activeOverlayEl = null; }
        if (activePinSheetEl) { activePinSheetEl.remove(); activePinSheetEl = null; }
        activeOverlayMsgId = null;
        try { if (mediaRec && mediaRec.state !== 'inactive') mediaRec.stop(); } catch {}
        recStream?.getTracks()?.forEach((t) => t.stop());
        clearPlayback();
        if (conv?.convId) setChatActivityState(conv.convId, 'idle');
      };
      const origClose = close;
      modalEl.querySelector('#dmChatBackBtn')?.addEventListener('click', origClose);

      const chatShell = modalEl.querySelector('#dmChatShell');
      const overlayHost = modalEl.querySelector('.modal-panel') || chatShell;
      const partnerWrap = modalEl.querySelector('#dmHeaderPartnerWrap');
      const muteBtn = modalEl.querySelector('#dmMuteBtn');
      const dropdown = modalEl.querySelector('#dmChatDropdown');
      const pinnedBannerWrap = modalEl.querySelector('#dmPinnedBannerWrap');
      const bannerWrap = modalEl.querySelector('#dmBannerWrap');
      const scrollEl = modalEl.querySelector('#dmMessagesScroll');

      const getDeletedMsgIds = () => new Set(messages.filter((m) => m.isDeleted).map((m) => m.msgId));
      const getActiveDmPins = () => filterActiveDmPins(dmPins, getDeletedMsgIds(), pinClockMs);
      const pinsFingerprint = (list) => (list || [])
        .map((p) => `${p.pinId}:${p.durationKey}:${p.pinnedAtMs}:${p.expiresAtMs}`)
        .join('|');

      const dismissPinListSheet = () => {
        if (activePinSheetEl) {
          activePinSheetEl.remove();
          activePinSheetEl = null;
        }
      };

      const clearActiveTapTimers = () => {
        for (const t of activeTapTimers) clearTimeout(t);
        activeTapTimers.clear();
      };

      const dismissReactionOverlay = () => {
        if (activeOverlayEl) {
          activeOverlayEl.remove();
          activeOverlayEl = null;
        }
        activeOverlayMsgId = null;
      };

      modalEl.addEventListener('keydown', (e) => {
        if (e.key === 'Escape' && activePinSheetEl) {
          e.preventDefault();
          e.stopPropagation();
          dismissPinListSheet();
          return;
        }
        if (e.key === 'Escape' && activeOverlayEl) {
          e.preventDefault();
          e.stopPropagation();
          dismissReactionOverlay();
        }
      }, true);

      const jumpToPinnedMessage = (pin, { advanceBanner = false } = {}) => {
        if (!pin || !scrollEl) return;
        const targetMsg = messages.find((m) => m.msgId === pin.msgId && !m.isDeleted);
        const bubbleEl = targetMsg ? scrollEl.querySelector(`[data-dm-bubble="${CSS.escape(pin.msgId)}"]`) : null;
        if (!targetMsg || !bubbleEl) {
          showToast(localizedText(lang, 'Bu mesaj daha eski sohbet geçmişinde', 'This message is in older chat history'));
          return;
        }
        const activePins = getActiveDmPins();
        if (advanceBanner && activePins.length > 1) {
          bannerPinIndex = (bannerPinIndex + 1) % activePins.length;
          renderPinnedBanner();
        }
        if (highlightPinTimer) clearTimeout(highlightPinTimer);
        highlightedPinMsgId = pin.msgId;
        scrollEl.querySelectorAll('.dm-bubble.is-pin-highlighted').forEach((el) => el.classList.remove('is-pin-highlighted'));
        void bubbleEl.offsetWidth;
        bubbleEl.classList.add('is-pin-highlighted');
        bubbleEl.scrollIntoView({ behavior: 'smooth', block: 'center' });
        highlightPinTimer = window.setTimeout(() => {
          highlightedPinMsgId = '';
          bubbleEl.classList.remove('is-pin-highlighted');
        }, 1400);
      };

      const handleUnpinDmPin = async (msgId) => {
        if (!conv || !msgId || unpinningMsgId || pinMutationBusy) return;
        unpinningMsgId = msgId;
        try {
          await unpinDmMessage(conv.convId, msgId);
          dmPins = dmPins.filter((p) => p.msgId !== msgId);
          renderPinnedBanner();
          renderMessages(false);
          if (activePinSheetEl) {
            if (getActiveDmPins().length) openPinnedMessagesSheet();
            else dismissPinListSheet();
          }
          showToast(localizedText(lang, 'Sabitleme kaldırıldı', 'Message unpinned'));
        } catch (err) {
          showToast(sanitizeErrorMessage(err));
        } finally {
          unpinningMsgId = '';
        }
      };

      const openPinPickerForDmMsg = (targetMsg) => {
        if (!conv || !targetMsg || !canPinDmMessage(conv, targetMsg, isBlockedByMe, hasBlockedMe) || pinMutationBusy) return;
        const activePins = getActiveDmPins();
        const existingPin = activePins.find((p) => p.msgId === targetMsg.msgId) || null;
        const willEvictOldest = !existingPin && activePins.length >= MAX_DM_ACTIVE_PINS;
        const pTitle = partner?.displayName || (partner?.username ? `@${partner.username}` : localizedText(lang, 'Kullanıcı', 'User'));
        const senderAuthor = targetMsg.senderUid === myUid ? localizedText(lang, 'Sen', 'You') : pTitle;
        const previewTxt = buildDmPinPreviewText(targetMsg, lang);

        openPinDurationPickerModal({
          openModal,
          showToast,
          lang,
          title: localizedText(lang, 'Mesajı Sabitle', 'Pin Message'),
          previewAuthor: senderAuthor,
          previewText: previewTxt,
          infoNote: willEvictOldest
            ? localizedText(
              lang,
              'En fazla 3 mesaj sabitlenebilir; en eski sabitleme otomatik kaldırılacak.',
              'Up to 3 messages can be pinned; the oldest pin will be replaced.'
            )
            : '',
          initialDurationKey: existingPin?.durationKey || 'permanent',
          onConfirm: async (durKey) => {
            pinMutationBusy = true;
            try {
              const { pin, evictedPinIds } = await pinDmMessage(conv, targetMsg, {
                myProfile: loadLocalProfile(),
                durationKey: durKey,
                existingActivePins: getActiveDmPins(),
                isBlockedByMe,
                hasBlockedMe,
                lang
              });
              const evictedSet = new Set(evictedPinIds || []);
              dmPins = [...dmPins.filter((p) => !evictedSet.has(p.pinId) && p.msgId !== pin.msgId), pin];
              pinClockMs = Date.now();
              bannerPinIndex = 0;
              renderPinnedBanner();
              renderMessages(false);
              showToast(localizedText(lang, 'Mesaj sabitlendi', 'Message pinned'));
            } finally {
              pinMutationBusy = false;
            }
          }
        });
      };

      const openPinnedMessagesSheet = () => {
        const activePins = getActiveDmPins();
        if (!activePins.length || !overlayHost) return;
        dismissPinListSheet();
        dismissReactionOverlay();

        const overlay = document.createElement('div');
        overlay.className = 'dm-react-sheet-overlay';
        overlay.setAttribute('role', 'dialog');
        overlay.setAttribute('aria-modal', 'true');
        overlay.addEventListener('click', (e) => {
          if (e.target === overlay) dismissPinListSheet();
        });

        const sheet = document.createElement('div');
        sheet.className = 'dm-react-sheet dm-pins-sheet';

        const grip = document.createElement('div');
        grip.className = 'dm-react-sheet-grip';
        sheet.appendChild(grip);

        const header = document.createElement('div');
        header.className = 'dm-react-sheet-header';
        const titleWrap = document.createElement('div');
        titleWrap.style.display = 'inline-flex';
        titleWrap.style.alignItems = 'center';
        titleWrap.style.gap = '8px';
        const pinIconSpan = document.createElement('span');
        pinIconSpan.style.display = 'inline-flex';
        pinIconSpan.style.color = 'var(--accent)';
        pinIconSpan.innerHTML = svgIcon('pushPin', 18);
        const titleEl = document.createElement('strong');
        titleEl.style.fontSize = '15.5px';
        titleEl.textContent = localizedText(
          lang,
          `Sabitlenen Mesajlar (${activePins.length}/${MAX_DM_ACTIVE_PINS})`,
          `Pinned Messages (${activePins.length}/${MAX_DM_ACTIVE_PINS})`
        );
        titleWrap.append(pinIconSpan, titleEl);

        const closeBtn = document.createElement('button');
        closeBtn.type = 'button';
        closeBtn.className = 'btn-icon-ghost';
        closeBtn.setAttribute('aria-label', localizedText(lang, 'Kapat', 'Close'));
        closeBtn.innerHTML = svgIcon('close', 18);
        closeBtn.addEventListener('click', dismissPinListSheet);
        header.append(titleWrap, closeBtn);
        sheet.appendChild(header);

        const listBox = document.createElement('div');
        listBox.className = 'dm-pins-sheet-list';

        for (const pin of activePins) {
          const remLabel = formatPinRemainingLabel(pin.expiresAtMs, lang, pinClockMs, { compact: false });
          const card = document.createElement('div');
          card.className = 'dm-pin-list-card';
          card.setAttribute('data-dm-pin-card', pin.msgId);

          const prevEl = document.createElement('div');
          prevEl.className = 'dm-pin-list-preview';
          prevEl.textContent = pin.previewText;

          const metaRow = document.createElement('div');
          metaRow.className = 'dm-pin-list-meta';
          const byEl = document.createElement('span');
          byEl.className = 'dm-pin-list-by';
          byEl.textContent = localizedText(lang, `Sabitleyen: ${pin.pinnedByName}`, `Pinned by ${pin.pinnedByName}`);
          metaRow.appendChild(byEl);
          if (remLabel) {
            const chip = document.createElement('span');
            chip.className = 'dm-pin-dur-chip';
            chip.textContent = remLabel;
            metaRow.appendChild(chip);
          }

          const actionsRow = document.createElement('div');
          actionsRow.className = 'dm-pin-list-actions';

          const jumpBtn = document.createElement('button');
          jumpBtn.type = 'button';
          jumpBtn.className = 'dm-pin-jump-btn';
          jumpBtn.innerHTML = `${svgIcon('northEast', 14)}<span>${escHtml(localizedText(lang, 'Mesaja Git', 'Go to Message'))}</span>`;
          jumpBtn.addEventListener('click', () => {
            dismissPinListSheet();
            jumpToPinnedMessage(pin, { advanceBanner: false });
          });

          const unpinBtn = document.createElement('button');
          unpinBtn.type = 'button';
          unpinBtn.className = 'dm-pin-remove-btn';
          unpinBtn.textContent = localizedText(lang, 'Kaldır', 'Unpin');
          unpinBtn.addEventListener('click', async () => {
            unpinBtn.disabled = true;
            await handleUnpinDmPin(pin.msgId);
          });

          actionsRow.append(jumpBtn, unpinBtn);
          card.append(prevEl, metaRow, actionsRow);
          listBox.appendChild(card);
        }

        sheet.appendChild(listBox);
        overlay.appendChild(sheet);
        overlayHost.appendChild(overlay);
        activePinSheetEl = overlay;
      };

      const renderPinnedBanner = () => {
        if (!pinnedBannerWrap) return;
        if (!conv || conv.status === 'declined' || isBlockedByMe || hasBlockedMe) {
          pinnedBannerWrap.innerHTML = '';
          dismissPinListSheet();
          return;
        }
        const activePins = getActiveDmPins();
        if (!activePins.length) {
          bannerPinIndex = 0;
          pinnedBannerWrap.innerHTML = '';
          dismissPinListSheet();
          return;
        }
        if (bannerPinIndex >= activePins.length) bannerPinIndex = 0;
        const currentPin = activePins[bannerPinIndex];
        const compactDur = formatPinRemainingLabel(currentPin.expiresAtMs, lang, pinClockMs, { compact: true });
        const barsHtml = activePins.length === 1
          ? '<span class="dm-pinned-bar single is-active"></span>'
          : activePins.map((_, idx) => `<span class="dm-pinned-bar count-${activePins.length}${idx === bannerPinIndex ? ' is-active' : ''}"></span>`).join('');

        const titleTxt = activePins.length > 1
          ? localizedText(lang, `Sabitlenen Mesaj · ${bannerPinIndex + 1}/${activePins.length}`, `Pinned Message · ${bannerPinIndex + 1}/${activePins.length}`)
          : localizedText(lang, 'Sabitlenen Mesaj', 'Pinned Message');

        pinnedBannerWrap.innerHTML = `
          <div class="dm-pinned-banner" id="dmPinnedBanner">
            <div class="dm-pinned-bars" aria-hidden="true">${barsHtml}</div>
            <button type="button" class="dm-pinned-body" id="dmPinnedJumpBtn">
              <div class="dm-pinned-top-row">
                <span class="dm-pinned-ico" aria-hidden="true">${svgIcon('pushPin', 13)}</span>
                <span class="dm-pinned-label">${escHtml(titleTxt)}</span>
                ${compactDur ? `<span class="dm-pinned-dur-chip">${escHtml(compactDur)}</span>` : ''}
              </div>
              <div class="dm-pinned-preview">${escHtml(currentPin.previewText)}</div>
            </button>
            ${activePins.length > 1
              ? `<button type="button" class="btn-icon-ghost dm-pinned-side-btn" id="dmPinnedOpenListBtn" aria-label="${localizedText(lang, 'Tüm sabitlenen mesajlar', 'All pinned messages')}" title="${localizedText(lang, 'Tüm sabitlenen mesajlar', 'All pinned messages')}">${svgIcon('unfoldMore', 18)}</button>`
              : `<button type="button" class="btn-icon-ghost dm-pinned-side-btn" id="dmPinnedQuickUnpinBtn" aria-label="${localizedText(lang, 'Sabitlemeyi Kaldır', 'Unpin')}" title="${localizedText(lang, 'Sabitlemeyi Kaldır', 'Unpin')}">${svgIcon('close', 17)}</button>`}
          </div>
        `;
        pinnedBannerWrap.querySelector('#dmPinnedJumpBtn')?.addEventListener('click', () => {
          jumpToPinnedMessage(currentPin, { advanceBanner: true });
        });
        pinnedBannerWrap.querySelector('#dmPinnedOpenListBtn')?.addEventListener('click', (e) => {
          e.stopPropagation();
          openPinnedMessagesSheet();
        });
        pinnedBannerWrap.querySelector('#dmPinnedQuickUnpinBtn')?.addEventListener('click', (e) => {
          e.stopPropagation();
          handleUnpinDmPin(currentPin.msgId);
        });
      };

      pinTickerId = window.setInterval(() => {
        if (closed) return;
        const prevFp = pinsFingerprint(getActiveDmPins());
        pinClockMs = Date.now();
        const nextPins = getActiveDmPins();
        const nextFp = pinsFingerprint(nextPins);
        if (prevFp !== nextFp || nextPins.length > 0) {
          renderPinnedBanner();
          if (prevFp !== nextFp) renderMessages(false);
        }
      }, 30000);

      const reactionsFingerprint = (map) => {
        if (!map || !map.size) return '';
        return [...map.entries()]
          .sort(([a], [b]) => a.localeCompare(b))
          .map(([mid, list]) => `${mid}:${list.map((r) => `${r.uid}=${r.emoji}@${r.updatedAtMs}`).join(',')}`)
          .join('|');
      };

      const copyTextToClipboard = async (rawText) => {
        const str = String(rawText || '');
        if (!str) return;
        try {
          if (navigator.clipboard?.writeText) {
            await navigator.clipboard.writeText(str);
          } else {
            const ta = document.createElement('textarea');
            ta.value = str;
            ta.setAttribute('readonly', '');
            ta.style.position = 'fixed';
            ta.style.opacity = '0';
            document.body.appendChild(ta);
            ta.select();
            document.execCommand('copy');
            ta.remove();
          }
          showToast(localizedText(lang, 'Kopyalandı', 'Copied'));
        } catch {
          showToast(localizedText(lang, 'Kopyalanamadı', 'Could not copy'));
        }
      };

      const openEditMessageModal = (msg) => {
        if (!msg || msg.isDeleted) return;
        openModal({
          title: localizedText(lang, 'Mesajı Düzenle', 'Edit Message'),
          bodyHtml: `<textarea class="input-field" id="dmEditMsgTextarea" rows="4" maxlength="1000" style="width:100%; resize:vertical;">${escHtml(msg.text || '')}</textarea>`,
          footerHtml: `
            <button type="button" class="btn-secondary" id="dmEditCancelBtn" style="flex:1;">${localizedText(lang, 'Vazgeç', 'Cancel')}</button>
            <button type="button" class="btn-primary" id="dmEditSaveBtn" style="flex:1;">${escHtml(st.save)}</button>
          `,
          onMount: (closeEd, edEl) => {
            edEl.querySelector('#dmEditCancelBtn')?.addEventListener('click', closeEd);
            edEl.querySelector('#dmEditSaveBtn')?.addEventListener('click', async () => {
              const nextTxt = (edEl.querySelector('#dmEditMsgTextarea')?.value || '').trim();
              if (!nextTxt) {
                showToast(localizedText(lang, 'Mesaj boş olamaz', 'Message cannot be empty'));
                return;
              }
              closeEd();
              try {
                const upd = await editDmMessage(conv, msg, nextTxt);
                messages = messages.map((x) => (x.msgId === upd.msgId ? upd : x));
                renderMessages(false);
              } catch (err) {
                showToast(sanitizeErrorMessage(err));
              }
            });
          }
        });
      };

      const triggerBubbleHeartBurst = (msgId) => {
        if (!scrollEl || !msgId) return;
        const wrap = scrollEl.querySelector(`[data-dm-bubble-wrap="${CSS.escape(msgId)}"]`);
        if (!wrap) return;
        wrap.querySelectorAll('.dm-heart-burst').forEach((n) => n.remove());
        const burst = document.createElement('span');
        burst.className = 'dm-heart-burst';
        burst.setAttribute('aria-hidden', 'true');
        burst.textContent = DM_DOUBLE_TAP_EMOJI;
        wrap.appendChild(burst);
        const timer = setTimeout(() => {
          activeTapTimers.delete(timer);
          burst.remove();
        }, 620);
        activeTapTimers.add(timer);
      };

      const updateBubbleReactionPill = (msgId) => {
        if (!scrollEl || !msgId) return;
        const wrap = scrollEl.querySelector(`[data-dm-bubble-wrap="${CSS.escape(msgId)}"]`);
        if (!wrap) return;
        const row = wrap.closest('.dm-msg-row');
        wrap.querySelectorAll('.dm-reactions-row, .dm-reaction-pill').forEach((el) => el.remove());
        const msg = messages.find((x) => x.msgId === msgId);
        const list = (!msg || msg.isDeleted) ? [] : (reactionsByMsgId.get(msgId) || []);
        const summary = summarizeMessageReactions(list, myUid);
        if (!summary || !summary.groups?.length) {
          wrap.classList.remove('has-reactions');
          row?.classList.remove('has-reactions-row');
          return;
        }
        const reactRow = document.createElement('div');
        reactRow.className = 'dm-reactions-row';
        reactRow.setAttribute('data-dm-reactions-row', msgId);
        summary.groups.forEach((group) => {
          const hasCount = Number(group.count || 0) > 1;
          const pill = document.createElement('button');
          pill.type = 'button';
          pill.className = `dm-reaction-pill${group.includesMe ? ' is-mine' : ''}${hasCount ? ' has-count' : ''}`;
          pill.setAttribute('data-dm-reaction-pill', msgId);
          pill.setAttribute('aria-label', localizedText(lang, 'Tepkileri gör', 'View reactions'));
          const emojiEl = document.createElement('span');
          emojiEl.className = 'dm-reaction-emoji';
          emojiEl.textContent = group.emoji;
          pill.appendChild(emojiEl);
          if (hasCount) {
            const countEl = document.createElement('span');
            countEl.className = 'dm-reaction-count';
            countEl.textContent = String(group.count);
            pill.appendChild(countEl);
          }
          pill.addEventListener('pointerdown', (e) => e.stopPropagation());
          pill.addEventListener('click', (e) => {
            e.stopPropagation();
            openReactionDetailsSheet(msgId);
          });
          reactRow.appendChild(pill);
        });
        wrap.appendChild(reactRow);
        wrap.classList.add('has-reactions');
        row?.classList.add('has-reactions-row');
      };

      const refreshBlockStatusOnDemand = async () => {
        try {
          const status = await fetchPairBlockStatus(partnerUid);
          if (closed || !status) return;
          const prevBlocked = isBlockedByMe || hasBlockedMe;
          isBlockedByMe = Boolean(status.isBlockedByMe);
          hasBlockedMe = Boolean(status.hasBlockedMe);
          const nowBlocked = isBlockedByMe || hasBlockedMe;
          if (nowBlocked) dismissReactionOverlay();
          if (prevBlocked !== nowBlocked) {
            renderHeader();
            renderMessages(false);
            renderComposer();
          }
        } catch {
          // Fail-closed: preserve previous valid block state on network/403/429 error
        }
      };

      const handleToggleReaction = async (msg, emoji, { playHeartAnim = false } = {}) => {
        if (!conv || !msg || !myUid) return;
        const transition = applyOptimisticReaction(reactionsByMsgId, {
          conv,
          msg,
          myUid,
          emoji,
          isBlockedByMe,
          hasBlockedMe
        });
        if (!transition) return;

        const seq = reactionTracker.begin(msg.msgId, reactionsByMsgId.get(msg.msgId) || [], myUid);
        reactionsByMsgId = transition.nextMap;
        updateBubbleReactionPill(msg.msgId);
        if (playHeartAnim && transition.operation === 'upsert' && String(emoji || '').trim() === DM_DOUBLE_TAP_EMOJI) {
          triggerBubbleHeartBurst(msg.msgId);
        }

        try {
          if (transition.operation === 'upsert') {
            await upsertReaction(conv, msg, emoji, {
              isBlockedByMe,
              hasBlockedMe,
              nowMs: transition.targetReaction?.updatedAtMs || Date.now()
            });
          } else {
            await deleteReaction(conv, msg, { isBlockedByMe, hasBlockedMe });
          }
          reactionTracker.markSuccess(msg.msgId, seq, transition.targetReaction);
        } catch (err) {
          if (!closed) {
            if (reactionTracker.shouldRollbackOnFailure(msg.msgId, seq)) {
              reactionsByMsgId = rollbackOptimisticReaction(
                reactionsByMsgId,
                msg.msgId,
                myUid,
                reactionTracker.confirmedReactionFor(msg.msgId)
              );
              updateBubbleReactionPill(msg.msgId);
            }
            if (err?.status === 403) {
              refreshBlockStatusOnDemand();
            }
            const warn = err?.status === 429
              ? localizedText(lang, 'Çok fazla istek, lütfen biraz bekle', 'Too many requests, please wait')
              : localizedText(lang, 'Tepki güncellenemedi', 'Could not update reaction');
            showToast(warn);
          }
        } finally {
          reactionTracker.finish(msg.msgId);
        }
      };

      const openReactionDetailsSheet = (msgId) => {
        const msg = messages.find((x) => x.msgId === msgId && !x.isDeleted);
        const list = reactionsByMsgId.get(msgId) || [];
        if (!msg || !list.length || !overlayHost) return;
        dismissReactionOverlay();

        const canRemoveMine = canReactToMessage(conv, msg, isBlockedByMe, hasBlockedMe);
        const myProfile = loadLocalProfile();
        const ordered = [...list].sort((a, b) => {
          if (a.uid === myUid && b.uid !== myUid) return -1;
          if (b.uid === myUid && a.uid !== myUid) return 1;
          return Number(a.updatedAtMs || 0) - Number(b.updatedAtMs || 0);
        });

        const overlay = document.createElement('div');
        overlay.className = 'dm-react-sheet-overlay';
        overlay.setAttribute('role', 'dialog');
        overlay.setAttribute('aria-modal', 'true');
        overlay.addEventListener('click', (e) => {
          if (e.target === overlay) dismissReactionOverlay();
        });

        const sheet = document.createElement('div');
        sheet.className = 'dm-react-sheet';

        const grip = document.createElement('div');
        grip.className = 'dm-react-sheet-grip';
        sheet.appendChild(grip);

        const header = document.createElement('div');
        header.className = 'dm-react-sheet-header';
        const titleEl = document.createElement('strong');
        titleEl.style.fontSize = '15px';
        titleEl.textContent = localizedText(lang, `Tepkiler (${ordered.length})`, `Reactions (${ordered.length})`);
        const closeBtn = document.createElement('button');
        closeBtn.type = 'button';
        closeBtn.className = 'btn-icon-ghost';
        closeBtn.setAttribute('aria-label', localizedText(lang, 'Kapat', 'Close'));
        closeBtn.innerHTML = svgIcon('close', 18);
        closeBtn.addEventListener('click', dismissReactionOverlay);
        header.append(titleEl, closeBtn);
        sheet.appendChild(header);

        for (const r of ordered) {
          const isMine = r.uid === myUid;
          const removable = isMine && canRemoveMine;
          const rowBtn = document.createElement(removable ? 'button' : 'div');
          if (removable) rowBtn.type = 'button';
          rowBtn.className = `dm-react-sheet-row${removable ? ' removable' : ''}`;

          const avWrap = document.createElement('div');
          avWrap.style.flexShrink = '0';
          const displayName = isMine
            ? localizedText(lang, 'Sen', 'You')
            : (partner?.displayName || (partner?.username ? `@${partner.username}` : localizedText(lang, 'Kullanıcı', 'User')));
          const avatarSrc = isMine
            ? (myProfile?.avatarThumbBase64 || myProfile?.avatarBase64 || '')
            : (partner?.avatarBase64 || '');
          avWrap.innerHTML = avatarCircleHtml(avatarSrc, displayName, 36);

          const info = document.createElement('div');
          info.style.flex = '1';
          info.style.minWidth = '0';
          const nameEl = document.createElement('strong');
          nameEl.style.display = 'block';
          nameEl.style.fontSize = '14px';
          nameEl.style.overflow = 'hidden';
          nameEl.style.textOverflow = 'ellipsis';
          nameEl.style.whiteSpace = 'nowrap';
          nameEl.textContent = displayName;
          info.appendChild(nameEl);

          const subText = removable
            ? localizedText(lang, 'Kaldırmak için dokun', 'Tap to remove')
            : (!isMine && partner?.username ? `@${partner.username}` : '');
          if (subText) {
            const subEl = document.createElement('span');
            subEl.className = 'muted-note';
            subEl.style.display = 'block';
            subEl.style.fontSize = '11.5px';
            subEl.textContent = subText;
            info.appendChild(subEl);
          }

          const emojiEl = document.createElement('span');
          emojiEl.className = 'dm-react-sheet-emoji';
          emojiEl.textContent = r.emoji;

          rowBtn.append(avWrap, info, emojiEl);
          if (removable) {
            rowBtn.addEventListener('click', () => {
              handleToggleReaction(msg, r.emoji, { playHeartAnim: false });
              dismissReactionOverlay();
            });
          }
          sheet.appendChild(rowBtn);
        }

        overlay.appendChild(sheet);
        overlayHost.appendChild(overlay);
        activeOverlayEl = overlay;
        activeOverlayMsgId = msgId;
      };

      const openFloatingReactionMenu = (msg, bubbleEl, { includeActions = true } = {}) => {
        if (!msg || msg.isDeleted || !overlayHost || !bubbleEl) return;
        const isMine = msg.senderUid === myUid;
        const canReact = canReactToMessage(conv, msg, isBlockedByMe, hasBlockedMe);
        const canPin = includeActions && canPinDmMessage(conv, msg, isBlockedByMe, hasBlockedMe);
        const isPinned = getActiveDmPins().some((p) => p.msgId === msg.msgId);
        const hasCopy = Boolean(msg.text && msg.text.trim());
        const canEdit = includeActions && isMine && canEditDmMessage(msg);
        const canDelete = includeActions && isMine && !msg.isDeleted;
        const canReport = includeActions && !isMine && !msg.isDeleted;
        const showActions = includeActions && (hasCopy || canEdit || canPin || canDelete || canReport);
        if (!canReact && !showActions) return;

        dismissReactionOverlay();
        activeOverlayMsgId = msg.msgId;
        const myEmoji = (reactionsByMsgId.get(msg.msgId) || []).find((r) => r.uid === myUid)?.emoji || null;
        const hasExtendedSelected = Boolean(myEmoji && DM_EXTENDED_REACTIONS.includes(myEmoji));

        const overlay = document.createElement('div');
        overlay.className = 'dm-react-overlay';
        overlay.addEventListener('click', (e) => {
          if (e.target === overlay) dismissReactionOverlay();
        });

        const popover = document.createElement('div');
        popover.className = `dm-react-popover ${isMine ? 'align-right' : 'align-left'}`;
        popover.addEventListener('click', (e) => e.stopPropagation());

        const positionPopover = () => {
          const shellRect = overlayHost.getBoundingClientRect();
          const bRect = bubbleEl.getBoundingClientRect();
          const popH = popover.offsetHeight || 60;
          const margin = 12;
          const gap = 8;
          const relTop = bRect.top - shellRect.top;
          const relBottom = bRect.bottom - shellRect.top;
          let top = relTop - popH - gap;
          if (top < margin) {
            const below = relBottom + gap;
            top = below + popH <= shellRect.height - margin
              ? below
              : Math.max(margin, Math.min(shellRect.height - popH - margin, (shellRect.height - popH) / 2));
          }
          popover.style.top = `${Math.round(top)}px`;
          if (isMine) {
            popover.style.right = '12px';
            popover.style.left = 'auto';
          } else {
            popover.style.left = '12px';
            popover.style.right = 'auto';
          }
        };

        if (canReact) {
          const bar = document.createElement('div');
          bar.className = 'dm-react-bar';
          bar.setAttribute('role', 'toolbar');
          bar.setAttribute('aria-label', localizedText(lang, 'Hızlı tepkiler', 'Quick reactions'));

          for (const emoji of DM_QUICK_REACTIONS) {
            const btn = document.createElement('button');
            btn.type = 'button';
            btn.className = `dm-react-emoji-btn${myEmoji === emoji ? ' selected' : ''}`;
            btn.setAttribute('data-dm-react-emoji', emoji);
            btn.textContent = emoji;
            btn.addEventListener('click', () => {
              dismissReactionOverlay();
              handleToggleReaction(msg, emoji, { playHeartAnim: false });
            });
            bar.appendChild(btn);
          }

          const extendedGrid = document.createElement('div');
          extendedGrid.className = 'dm-react-extended hidden';
          for (const emoji of DM_EXTENDED_REACTIONS) {
            const btn = document.createElement('button');
            btn.type = 'button';
            btn.className = `dm-react-emoji-btn${myEmoji === emoji ? ' selected' : ''}`;
            btn.setAttribute('data-dm-react-emoji', emoji);
            btn.textContent = emoji;
            btn.addEventListener('click', () => {
              dismissReactionOverlay();
              handleToggleReaction(msg, emoji, { playHeartAnim: false });
            });
            extendedGrid.appendChild(btn);
          }

          const moreBtn = document.createElement('button');
          moreBtn.type = 'button';
          moreBtn.className = `dm-react-more-btn${hasExtendedSelected ? ' has-extended' : ''}`;
          moreBtn.setAttribute('data-dm-react-more', '1');
          moreBtn.setAttribute('aria-label', localizedText(lang, 'Daha fazla tepki', 'More reactions'));
          moreBtn.innerHTML = svgIcon('add', 18);
          moreBtn.addEventListener('click', () => {
            const willExpand = extendedGrid.classList.contains('hidden');
            extendedGrid.classList.toggle('hidden', !willExpand);
            moreBtn.classList.toggle('expanded', willExpand);
            moreBtn.innerHTML = svgIcon(willExpand ? 'close' : 'add', 18);
            requestAnimationFrame(positionPopover);
          });
          bar.appendChild(moreBtn);
          popover.append(bar, extendedGrid);
        }

        if (showActions) {
          const card = document.createElement('div');
          card.className = 'dm-react-actions-card';

          const addAction = (iconName, label, onClick, isDanger = false) => {
            const btn = document.createElement('button');
            btn.type = 'button';
            btn.className = `dm-react-action-item${isDanger ? ' danger' : ''}`;
            const icWrap = document.createElement('span');
            icWrap.style.display = 'inline-flex';
            icWrap.innerHTML = svgIcon(iconName, 17);
            const txt = document.createElement('span');
            txt.textContent = label;
            btn.append(icWrap, txt);
            btn.addEventListener('click', () => {
              dismissReactionOverlay();
              onClick();
            });
            card.appendChild(btn);
          };

          if (hasCopy) {
            addAction('contentCopy', localizedText(lang, 'Kopyala', 'Copy'), () => copyTextToClipboard(msg.text));
          }
          if (canEdit) {
            addAction(
              'edit',
              localizedText(lang, `Düzenle (${dmEditRemainingMinutes(msg)} dk)`, `Edit (${dmEditRemainingMinutes(msg)}m)`),
              () => openEditMessageModal(msg)
            );
          }
          if (canPin) {
            addAction(
              isPinned ? 'schedule' : 'pushPinOutline',
              isPinned
                ? localizedText(lang, 'Süreyi Değiştir', 'Change Duration')
                : localizedText(lang, 'Sabitle', 'Pin'),
              () => openPinPickerForDmMsg(msg)
            );
            if (isPinned) {
              addAction(
                'pushPin',
                localizedText(lang, 'Sabitlemeyi Kaldır', 'Unpin'),
                () => handleUnpinDmPin(msg.msgId)
              );
            }
          }
          if (canReport) {
            addAction(
              'flag',
              localizedText(lang, 'Şikayet Et', 'Report'),
              () => openReportModal({
                openModal,
                showToast,
                lang,
                targetType: 'dm_message',
                targetId: msg.msgId,
                targetOwnerUid: msg.senderUid,
                targetOwnerUsername: msg.senderUsername || partner?.username || '',
                convId: conv.convId,
                snapshotText: msg.text || msg.sharedPostCaption || '',
                onBlocked: () => {
                  isBlockedByMe = true;
                  renderComposer();
                }
              }),
              true
            );
          }
          if (canDelete) {
            addAction(
              'deleteOutline',
              localizedText(lang, 'Mesajı Sil', 'Delete Message'),
              async () => {
                try {
                  const tomb = await softDeleteDmMessage(conv, msg);
                  messages = messages.map((x) => (x.msgId === tomb.msgId ? tomb : x));
                  dmPins = dmPins.filter((p) => p.msgId !== tomb.msgId);
                  renderPinnedBanner();
                  renderMessages(false);
                } catch (err) {
                  showToast(sanitizeErrorMessage(err));
                }
              },
              true
            );
          }
          popover.appendChild(card);
        }

        overlay.appendChild(popover);
        overlayHost.appendChild(overlay);
        activeOverlayEl = overlay;
        positionPopover();
      };
      const playLabel = localizedText(lang, 'Oynat', 'Play');
      const pauseLabel = localizedText(lang, 'Duraklat', 'Pause');
      const voiceError = localizedText(lang, 'Ses oynatılamadı', 'Could not play audio');

      function clearPlayback() {
        const previous = playback;
        playback = null;
        if (!previous) return;
        previous.audio.pause();
        previous.audio.removeAttribute('src');
        previous.audio.load();
        if (previous.url) URL.revokeObjectURL(previous.url);
      }

      function updateVoiceControls(id) {
        const player = scrollEl.querySelector(`[data-dm-voice="${CSS.escape(id)}"]`);
        if (!player) return;
        const state = playback?.id === id ? playback : null;
        const audio = state?.audio;
        const playing = audio && !audio.paused && !state.error;
        const duration = Number.isFinite(audio?.duration) && audio.duration > 0 ? audio.duration : Number(player.dataset.duration);
        const position = audio?.ended ? 0 : audio?.currentTime || 0;
        const button = player.querySelector('[data-dm-audio-play]');
        button.disabled = Boolean(state?.loading);
        button.setAttribute('aria-label', playing ? pauseLabel : playLabel);
        const icon = state?.loading ? 'loading' : playing ? 'pause' : 'playArrow';
        if (button.dataset.icon !== icon) {
          button.dataset.icon = icon;
          button.innerHTML = icon === 'loading' ? '<span class="dm-voice-spinner"></span>' : svgIcon(icon, 18);
        }
        const seek = player.querySelector('[data-dm-audio-seek]');
        seek.disabled = !audio || audio.readyState === 0 || !duration || Boolean(state?.error);
        seek.max = duration || 1;
        if (!seek.matches(':active')) seek.value = position;
        player.querySelector('[data-dm-audio-time]').textContent = state?.error
          ? voiceError
          : `${fmtVoiceTime(position)} / ${fmtVoiceTime(duration)}`;
      }

      async function toggleVoice(id) {
        const message = messages.find((entry) => entry.msgId === id && !entry.isDeleted);
        if (!message || closed) return;
        let state = playback;
        if (state?.id === id && !state.error) {
          if (state.loading) return;
          if (!state.audio.paused) {
            state.audio.pause();
            return;
          }
        } else {
          clearPlayback();
          if (state) updateVoiceControls(state.id);
          state = { id, audio: new Audio(), loading: true, error: false, url: '' };
          playback = state;
          state.audio.preload = 'metadata';
          const refresh = () => { if (playback === state) updateVoiceControls(id); };
          for (const event of ['loadedmetadata', 'durationchange', 'timeupdate', 'playing', 'pause', 'ended', 'seeked']) {
            state.audio.addEventListener(event, refresh);
          }
          state.audio.addEventListener('error', () => {
            if (playback !== state) return;
            state.loading = false;
            state.error = true;
            refresh();
          });
          updateVoiceControls(id);
        }
        try {
          if (!state.url) {
            const blob = await loadDmAudioBlob(conv.convId, message);
            if (playback !== state) return;
            state.url = URL.createObjectURL(blob);
            state.audio.src = state.url;
          }
          state.audio.playbackRate = speedMap.get(id) || 1;
          if (state.audio.ended) state.audio.currentTime = 0;
          await state.audio.play();
        } catch (error) {
          if (playback === state && !['AbortError', 'NotAllowedError'].includes(error?.name)) state.error = true;
        } finally {
          if (playback === state) {
            state.loading = false;
            updateVoiceControls(id);
          }
        }
      }
      const gifMount = modalEl.querySelector('#dmGifDrawerMount');
      const compMount = modalEl.querySelector('#dmComposerMount');

      const renderHeader = () => {
        if (muteBtn) {
          muteBtn.innerHTML = svgIcon(isMuted ? 'volumeOff' : 'volumeUp', 20);
          muteBtn.style.color = isMuted ? 'var(--accent)' : '';
        }
        const blkSpan = modalEl.querySelector('#dmActBlockTxt');
        if (blkSpan) blkSpan.textContent = isBlockedByMe ? localizedText(lang, 'Engeli Kaldır', 'Unblock') : localizedText(lang, 'Engelle', 'Block');
        const actMuteBtn = modalEl.querySelector('#dmActToggleMute');
        if (actMuteBtn) actMuteBtn.innerHTML = `${svgIcon(isMuted ? 'volumeUp' : 'volumeOff', 15)} ${isMuted ? localizedText(lang, 'Sesi Aç', 'Unmute') : localizedText(lang, 'Sessize Al', 'Mute')}`;

        if (!partner || !partnerWrap) return;
        const pTitle = partner.displayName || (partner.username ? `@${partner.username}` : 'Kullanıcı');
        const subLabel = (() => {
          if (isBlockedByMe || hasBlockedMe) return '';
          if (partnerActivity === 'typing') return localizedText(lang, 'yazıyor...', 'typing...');
          if (partnerActivity === 'capturing_photo') return localizedText(lang, 'fotoğraf çekiyor...', 'taking a photo...');
          if (partnerActivity === 'uploading_photo') return localizedText(lang, 'fotoğraf yüklüyor...', 'uploading a photo...');
          if (partnerActivity === 'recording_audio') return localizedText(lang, 'ses kaydediyor...', 'recording audio...');
          if (presence?.effectiveOnline) return localizedText(lang, 'Çevrimiçi', 'Online');
          if (presence?.lastOnlineAtMs) return localizedText(lang, `Son görülme: ${fmtDmRel(presence.lastOnlineAtMs)}`, `Last seen: ${fmtDmRel(presence.lastOnlineAtMs)}`);
          return partner.username ? `@${partner.username}` : '';
        })();
        const liveHighlight = partnerActivity !== 'idle' || presence?.effectiveOnline;
        partnerWrap.innerHTML = `
          <div class="dm-avatar-wrap avatar-clickable-zoom" id="dmPartnerAvBtn">
            ${avatarCircleHtml(partner.avatarBase64, pTitle, 36)}
            ${presence?.effectiveOnline && !isBlockedByMe && !hasBlockedMe ? '<span class="dm-online-dot"></span>' : ''}
          </div>
          <div id="dmPartnerInfoBtn" style="min-width:0; flex:1; cursor:pointer;">
            <strong style="font-size:14.5px; display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${escHtml(pTitle)}</strong>
            ${subLabel ? `<span style="font-size:11.5px; color:${liveHighlight ? 'var(--accent)' : 'var(--ink-muted)'}; display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${escHtml(subLabel)}</span>` : ''}
          </div>
        `;
        const openPartnerProfile = () => {
          const targetUid = partner?.uid || partnerUid;
          if (!targetUid) return;
          origClose();
          onOpenPublicProfile?.(targetUid, false);
        };
        bindLongPressElement(
          partnerWrap.querySelector('#dmPartnerAvBtn'),
          () => openAvatarZoomModal({ avatarSrc: partner.avatarBase64, displayName: partner.displayName, username: partner.username, lang }),
          openPartnerProfile
        );
        partnerWrap.querySelector('#dmPartnerInfoBtn')?.addEventListener('click', openPartnerProfile);
      };

      const renderMessages = (scrollBottom = false) => {
        if (!scrollEl || !conv) return;
        if (bannerWrap) {
          if (conv.status === 'request' && conv.recipientUid === myUid && !isBlockedByMe && !hasBlockedMe) {
            const pTitle = partner?.displayName || (partner?.username ? `@${partner.username}` : 'Kullanıcı');
            bannerWrap.innerHTML = `
              <div class="card" style="background:var(--accent-soft); border-color:var(--accent); display:flex; flex-direction:column; gap:8px; margin-bottom:8px;">
                <span style="font-size:12.5px; font-weight:600;">${escHtml(pTitle)} sana mesaj isteği gönderdi. Yanıtlamak için kabul et.</span>
                <div class="btn-row">
                  <button type="button" class="btn-primary btn-sm" id="dmReqAcceptBtn">${localizedText(lang, 'Kabul Et', 'Accept')}</button>
                  <button type="button" class="btn-secondary btn-sm" id="dmReqDeclineBtn">${localizedText(lang, 'Reddet', 'Decline')}</button>
                  <button type="button" class="btn-danger-outline btn-sm" id="dmReqBlockBtn">${localizedText(lang, 'Engelle', 'Block')}</button>
                </div>
              </div>
            `;
            bannerWrap.querySelector('#dmReqAcceptBtn')?.addEventListener('click', async () => {
              try {
                conv = await updateMessageRequestStatus(conv, 'accepted');
                renderMessages(false);
                renderComposer();
              } catch (err) { showToast(sanitizeErrorMessage(err)); }
            });
            bannerWrap.querySelector('#dmReqDeclineBtn')?.addEventListener('click', async () => {
              try {
                await updateMessageRequestStatus(conv, 'declined');
                origClose();
              } catch (err) { showToast(sanitizeErrorMessage(err)); }
            });
            bannerWrap.querySelector('#dmReqBlockBtn')?.addEventListener('click', async () => {
              try {
                await blockUser(partnerUid);
                isBlockedByMe = true;
                renderPinnedBanner();
                renderMessages(false);
                renderComposer();
              } catch (err) { showToast(sanitizeErrorMessage(err)); }
            });
          } else {
            bannerWrap.innerHTML = '';
          }
        }

        const lastOwn = [...messages].reverse().find((x) => x.senderUid === myUid);
        const partnerRead = convPartnerLastRead(conv, myUid);
        const activePinSet = new Set(getActiveDmPins().map((p) => p.msgId));
        if (playback && messages.some((message) => message.msgId === playback.id && message.isDeleted)) clearPlayback();
        clearActiveTapTimers();
        const prevScrollTop = scrollEl.scrollTop;

        scrollEl.innerHTML = messages.length === 0
          ? `<div class="card muted-note" style="text-align:center; padding:22px;">${localizedText(lang, 'Sohbeti başlatmak için bir mesaj gönder.', 'Send a message to start chatting.')}</div>`
          : messages.map((m) => {
              const isMine = m.senderUid === myUid;
              const isPinned = !m.isDeleted && activePinSet.has(m.msgId);
              const isPinHighlighted = highlightedPinMsgId === m.msgId;
              const showClock = expandedTimeId === m.msgId;
              const clockHtml = showClock ? `<span class="dm-msg-time-side">${escHtml(fmtClockHHMM(m.createdAtMs))}</span>` : '';
              const seen = isMine && lastOwn?.msgId === m.msgId ? (partnerRead >= m.createdAtMs && m.createdAtMs > 0) : false;
              const photoSrc = !m.isDeleted && (m.msgType === 'photo' || m.msgType === 'post_reply') ? safeImgSrc(m.mediaBase64) : '';
              const canReact = canReactToMessage(conv, m, isBlockedByMe, hasBlockedMe);
              const hoverReactHtml = canReact
                ? `<button type="button" class="dm-hover-react-btn" data-dm-hover-react="${escHtml(m.msgId)}" aria-label="${localizedText(lang, 'Tepki ekle', 'Add reaction')}" title="${localizedText(lang, 'Tepki ekle', 'Add reaction')}">${svgIcon('addReaction', 16)}</button>`
                : '';

              let inner = '';
              if (m.isDeleted) {
                inner = `<span>${localizedText(lang, 'Bu mesaj silindi', 'This message was deleted')}</span>`;
              } else {
                const borrowCardHtml = (() => {
                  const statusPillHtml = (stKey, ownerPersp = false) => {
                    const lbl = formatBorrowStatusLabel(stKey, ownerPersp, lang);
                    if (!lbl) return '';
                    const ic = stKey === BORROW_STATUS.ACCEPTED ? 'checkCircle'
                      : (stKey === BORROW_STATUS.DECLINED || stKey === BORROW_STATUS.CANCELLED ? 'close'
                        : (stKey === BORROW_STATUS.RETURNED ? 'checkCircle' : 'schedule'));
                    return `<span class="borrow-status-pill is-${escHtml(stKey)}">${svgIcon(ic, 12)} <span>${escHtml(lbl)}</span></span>`;
                  };
                  if (m.msgType === 'borrow_request' && m.sharedPostId) {
                    const reqId = m.sharedPostId;
                    const liveReq = borrowReqMap.get(reqId) || getCachedBorrowRequest(reqId) || null;
                    const parsedCap = parseBorrowRequestCaption(m.sharedPostCaption || '');
                    const itemName = liveReq?.itemName || parsedCap.itemName || localizedText(lang, 'Parça', 'Piece');
                    const durDisplay = formatBorrowDurationLabel(liveReq?.durationLabel || parsedCap.durationLabel || '', lang);
                    const thumbSrc = safeImgSrc(liveReq?.itemThumb || m.sharedPostThumb || '');
                    const ownerUid = liveReq?.ownerUid || m.sharedPostOwnerUid || '';
                    const requesterUid = liveReq?.requesterUid || m.senderUid || '';
                    const isOwner = Boolean(myUid && myUid === ownerUid);
                    const isRequester = Boolean(myUid && myUid === requesterUid);
                    const status = liveReq?.status || BORROW_STATUS.PENDING;
                    const defaultAutoText = `"${itemName}" parçasını ödünç almak istiyor.`;
                    const rawNote = String(liveReq?.note || '').trim() || (String(m.text || '').trim() !== defaultAutoText ? String(m.text || '').trim() : '');
                    const isBusy = busyBorrowIds.has(reqId);
                    let actionsHtml = '';
                    if (isOwner && status === BORROW_STATUS.PENDING) {
                      actionsHtml = `
                        <div class="dm-borrow-actions">
                          <button type="button" class="btn-primary btn-sm borrow-accent-btn" data-borrow-action="accept" data-borrow-req-id="${escHtml(reqId)}" ${isBusy ? 'disabled' : ''}>${svgIcon('check', 14)} ${localizedText(lang, 'Onayla', 'Approve')}</button>
                          <button type="button" class="btn-secondary btn-sm" data-borrow-action="decline" data-borrow-req-id="${escHtml(reqId)}" ${isBusy ? 'disabled' : ''}>${localizedText(lang, 'Reddet', 'Decline')}</button>
                        </div>
                      `;
                    } else if (isRequester && status === BORROW_STATUS.PENDING) {
                      actionsHtml = `
                        <div class="dm-borrow-actions">
                          <button type="button" class="btn-secondary btn-sm" data-borrow-action="withdraw" data-borrow-req-id="${escHtml(reqId)}" ${isBusy ? 'disabled' : ''}>${localizedText(lang, 'Geri Çek', 'Withdraw')}</button>
                        </div>
                      `;
                    } else if (isOwner && status === BORROW_STATUS.ACCEPTED) {
                      actionsHtml = `
                        <div class="dm-borrow-actions">
                          <button type="button" class="btn-secondary btn-sm" data-borrow-action="return" data-borrow-req-id="${escHtml(reqId)}" ${isBusy ? 'disabled' : ''}>${svgIcon('checkCircle', 14)} ${localizedText(lang, 'İade Edildi', 'Mark Returned')}</button>
                        </div>
                      `;
                    }
                    return `
                      <div class="dm-borrow-card">
                        <div class="dm-borrow-head">
                          <span class="dm-borrow-kicker">${svgIcon('swapHoriz', 14)} ${localizedText(lang, 'Ödünç İsteği', 'Borrow Request')}</span>
                          ${!(isOwner && status === BORROW_STATUS.PENDING) ? statusPillHtml(status, isOwner) : ''}
                        </div>
                        <div class="dm-borrow-body">
                          ${thumbSrc ? `<button type="button" class="dm-borrow-thumb-btn" data-borrow-zoom="${escHtml(reqId)}" aria-label="${localizedText(lang, 'Görseli büyüt', 'Zoom image')}"><img src="${thumbSrc}" alt="${escHtml(itemName)}" /></button>` : ''}
                          <div class="dm-borrow-info">
                            <strong class="dm-borrow-title">${escHtml(itemName)}</strong>
                            ${durDisplay ? `<span class="dm-borrow-dur">${svgIcon('schedule', 11)} ${escHtml(durDisplay)}</span>` : ''}
                          </div>
                        </div>
                        ${rawNote ? `<div class="dm-borrow-note">${escHtml(rawNote)}</div>` : ''}
                        ${actionsHtml}
                      </div>
                    `;
                  }
                  if (m.msgType === 'borrow_response' && m.sharedPostId) {
                    const parsedResp = parseBorrowResponseCaption(m.sharedPostCaption || '');
                    const itemName = parsedResp.itemName || localizedText(lang, 'Parça', 'Piece');
                    const thumbSrc = safeImgSrc(m.sharedPostThumb || '');
                    const summaryText = parsedResp.accepted
                      ? localizedText(lang, `"${itemName}" için ödünç alma isteğini onayladı.`, `Approved the borrow request for "${itemName}".`)
                      : localizedText(lang, `"${itemName}" için ödünç alma isteğini reddetti.`, `Declined the borrow request for "${itemName}".`);
                    return `
                      <div class="dm-borrow-card dm-borrow-response-card ${parsedResp.accepted ? 'is-accepted' : 'is-declined'}">
                        <div class="dm-borrow-body">
                          ${thumbSrc ? `<button type="button" class="dm-borrow-thumb-btn is-sm" data-borrow-zoom-msg="${escHtml(m.msgId)}" aria-label="${localizedText(lang, 'Görseli büyüt', 'Zoom image')}"><img src="${thumbSrc}" alt="${escHtml(itemName)}" /></button>` : ''}
                          <div class="dm-borrow-info">
                            <strong class="dm-borrow-title">${escHtml(itemName)}</strong>
                            ${statusPillHtml(parsedResp.accepted ? BORROW_STATUS.ACCEPTED : BORROW_STATUS.DECLINED, false)}
                          </div>
                        </div>
                        <div class="dm-borrow-resp-text">${escHtml(summaryText)}</div>
                      </div>
                    `;
                  }
                  return '';
                })();

                const postCard = (m.msgType === 'shared_post' || m.msgType === 'post_reply') && m.sharedPostId
                  ? `
                    <div class="dm-shared-post-card" data-dm-open-post="${escHtml(m.sharedPostId)}" data-dm-open-owner="${escHtml(m.sharedPostOwnerUid)}">
                      <span class="accent-note" style="font-size:11px; font-weight:700;">${m.msgType === 'post_reply' ? 'Gönderine yanıt' : 'Paylaşılan Gönderi'} · @${escHtml(m.sharedPostOwnerUsername || '')}</span>
                      ${safeImgSrc(m.sharedPostThumb) ? `<img src="${escHtml(safeImgSrc(m.sharedPostThumb))}" alt="" />` : ''}
                      ${m.sharedPostCaption ? `<span style="font-size:12px; color:var(--ink);">${escHtml(m.sharedPostCaption)}</span>` : ''}
                    </div>
                  ` : '';

                const photoHtml = photoSrc
                  ? `<button type="button" class="dm-photo-button" data-dm-zoom-img="${escHtml(m.msgId)}" aria-label="${localizedText(lang, 'Fotoğrafı aç', 'Open photo')}"><img src="${escHtml(photoSrc)}" alt="" draggable="false"></button>`
                  : '';

                const gifSrc = m.msgType === 'gif'
                  ? (isSafeExternalGifUrl(m.mediaUrl) ? m.mediaUrl : (isSafeGifDataUrl(m.mediaBase64) ? m.mediaBase64 : safeImgSrc(m.mediaBase64)))
                  : '';
                const gifHtml = gifSrc ? `<img src="${escHtml(gifSrc)}" style="width:100%; max-height:180px; border-radius:10px; object-fit:contain;" alt="GIF" />` : '';

                const vidHtml = m.msgType === 'video'
                  ? `<button type="button" class="btn-secondary btn-sm" data-dm-play-vid="${escHtml(m.msgId)}" data-dm-chunks="${m.chunkCount}" data-dm-mime="${escHtml(m.mediaMime || 'video/mp4')}">${svgIcon('playArrow', 16)} Video (${m.mediaDurationSec || 0} sn)</button><div data-dm-vid-mount="${escHtml(m.msgId)}"></div>`
                  : '';

                const curSpd = speedMap.get(m.msgId) || 1;
                const audioHtml = m.msgType === 'audio' && (m.mediaBase64 || m.chunkCount > 0)
                  ? `
                    <div class="dm-voice-player" data-dm-voice="${escHtml(m.msgId)}" data-duration="${Number(m.mediaDurationSec) || 0}">
                      <button type="button" class="dm-voice-play" data-dm-audio-play data-icon="playArrow" aria-label="${playLabel}">${svgIcon('playArrow', 18)}</button>
                      <div class="dm-voice-progress">
                        <span data-dm-audio-time>0:00 / ${fmtVoiceTime(m.mediaDurationSec)}</span>
                        <input type="range" data-dm-audio-seek min="0" max="1" step="0.01" value="0" disabled aria-label="${localizedText(lang, 'Oynatma konumu', 'Playback position')}">
                      </div>
                      <button type="button" class="dm-speed-pill" data-dm-audio-speed>${curSpd}x</button>
                    </div>
                  ` : '';

                const txtHtml = (m.text && m.msgType !== 'borrow_request' && m.msgType !== 'borrow_response') ? `<div style="white-space:pre-line;">${escHtml(m.text)}</div>` : '';
                const pinMetaHtml = isPinned
                  ? `
                    <div class="dm-bubble-pin-meta">
                      ${m.editedAtMs > 0 ? `<span class="dm-edited-tag">${localizedText(lang, 'değiştirildi ·', 'edited ·')}</span>` : ''}
                      <span class="dm-bubble-pin-ico" aria-label="${localizedText(lang, 'Sabitlenmiş mesaj', 'Pinned message')}">${svgIcon('pushPin', 11)}</span>
                      <span class="dm-bubble-pin-time">${escHtml(fmtClockHHMM(m.createdAtMs))}</span>
                    </div>
                  `
                  : (m.editedAtMs > 0 ? `<span class="dm-edited-tag">${localizedText(lang, 'değiştirildi', 'edited')}</span>` : '');
                inner = `${borrowCardHtml}${postCard}${photoHtml}${gifHtml}${vidHtml}${audioHtml}${txtHtml}${pinMetaHtml}`;
              }

              return `
                <div class="dm-msg-row ${isMine ? 'mine' : 'theirs'}">
                  ${isMine ? `${clockHtml}${hoverReactHtml}` : ''}
                  <div class="dm-bubble-wrap ${photoSrc ? 'has-photo-wrap' : ''}" data-dm-bubble-wrap="${escHtml(m.msgId)}">
                    <div class="dm-bubble ${m.isDeleted ? 'deleted' : ''} ${photoSrc ? 'has-photo' : ''} ${isPinHighlighted ? 'is-pin-highlighted' : ''}" data-dm-bubble="${escHtml(m.msgId)}" data-dm-mine="${isMine && !m.isDeleted ? '1' : '0'}">${inner}</div>
                  </div>
                  ${!isMine ? `${hoverReactHtml}${clockHtml}` : ''}
                </div>
                ${isMine && lastOwn?.msgId === m.msgId ? `
                  <div class="dm-receipt-row" style="color:${seen ? 'var(--accent)' : 'var(--ink-muted)'};">
                    ${svgIcon(seen ? 'doneAll' : 'check', 13)}<span>${seen ? localizedText(lang, 'Görüldü', 'Seen') : localizedText(lang, 'İletildi', 'Delivered')}</span>
                  </div>
                ` : ''}
              `;
            }).join('');

        // Mount safe textContent reaction pills for all messages
        messages.forEach((m) => {
          if (!m.isDeleted) updateBubbleReactionPill(m.msgId);
        });

        // Desktop hover reaction icon
        scrollEl.querySelectorAll('[data-dm-hover-react]').forEach((btn) => {
          btn.addEventListener('click', (e) => {
            e.stopPropagation();
            const mid = btn.dataset.dmHoverReact;
            const target = messages.find((x) => x.msgId === mid && !x.isDeleted);
            const bubbleEl = scrollEl.querySelector(`[data-dm-bubble="${CSS.escape(mid)}"]`);
            if (target && bubbleEl) openFloatingReactionMenu(target, bubbleEl, { includeActions: true });
          });
        });

        // Unified single-tap / double-tap / long-press / right-click on active bubbles (1:1 Android)
        scrollEl.querySelectorAll('[data-dm-bubble]').forEach((b) => {
          const msgId = b.dataset.dmBubble;
          const targetMsg = messages.find((x) => x.msgId === msgId);
          if (!targetMsg) return;

          if (targetMsg.isDeleted) {
            b.addEventListener('click', () => {
              expandedTimeId = expandedTimeId === msgId ? null : msgId;
              renderMessages(false);
            });
            return;
          }

          let holdTimer = null;
          let tapTimer = null;
          let lastTapAt = 0;
          let longPressed = false;
          let moved = false;
          let pointerActive = false;
          let startX = 0;
          let startY = 0;

          const clearHold = () => {
            if (holdTimer) { clearTimeout(holdTimer); holdTimer = null; }
          };
          const clearPendingTap = () => {
            if (tapTimer) {
              clearTimeout(tapTimer);
              activeTapTimers.delete(tapTimer);
              tapTimer = null;
            }
          };

          b.addEventListener('pointerdown', (e) => {
            if (e.button !== undefined && e.button !== 0) return;
            if (e.target?.closest?.('.dm-voice-player, [data-dm-play-vid], [data-dm-vid-mount], [data-borrow-action], [data-borrow-zoom], [data-borrow-zoom-msg], input, audio, video, a')) return;
            pointerActive = true;
            longPressed = false;
            moved = false;
            startX = e.clientX || 0;
            startY = e.clientY || 0;
            clearHold();
            holdTimer = setTimeout(() => {
              if (!pointerActive || moved || !b.isConnected) return;
              longPressed = true;
              holdTimer = null;
              clearPendingTap();
              lastTapAt = 0;
              openFloatingReactionMenu(targetMsg, b, { includeActions: true });
            }, 460);
          });

          b.addEventListener('pointermove', (e) => {
            if (!pointerActive) return;
            if (Math.abs((e.clientX || 0) - startX) > 10 || Math.abs((e.clientY || 0) - startY) > 10) {
              moved = true;
              clearHold();
            }
          });

          const cancelPointer = () => {
            pointerActive = false;
            clearHold();
          };
          b.addEventListener('pointercancel', cancelPointer);
          b.addEventListener('pointerleave', (e) => {
            if (e.pointerType === 'mouse') cancelPointer();
          });

          b.addEventListener('pointerup', (e) => {
            clearHold();
            const wasActive = pointerActive;
            pointerActive = false;
            if (longPressed) {
              e.preventDefault();
              e.stopPropagation();
              return;
            }
            if (!wasActive || moved) return;
            if (e.target?.closest?.('.dm-voice-player, [data-dm-play-vid], [data-dm-vid-mount], [data-borrow-action], [data-borrow-zoom], [data-borrow-zoom-msg], input, audio, video, a')) return;

            const photoBtn = e.target?.closest?.('[data-dm-zoom-img]');
            const postCard = e.target?.closest?.('[data-dm-open-post]');
            const now = performance.now();
            const canReact = canReactToMessage(conv, targetMsg, isBlockedByMe, hasBlockedMe);

            if (canReact && lastTapAt && (now - lastTapAt) <= 270) {
              clearPendingTap();
              lastTapAt = 0;
              handleToggleReaction(targetMsg, DM_DOUBLE_TAP_EMOJI, { playHeartAnim: true });
              return;
            }

            lastTapAt = now;
            clearPendingTap();
            const runSingleTap = () => {
              if (!b.isConnected || closed) return;
              if (photoBtn) {
                const img = photoBtn.querySelector('img');
                if (img?.src) openDmPhotoPreview(openModal, img.src, targetMsg.msgId, lang, photoBtn);
              } else if (postCard) {
                origClose();
                onOpenSinglePost?.(postCard.dataset.dmOpenPost, postCard.dataset.dmOpenOwner || '');
              } else {
                expandedTimeId = expandedTimeId === msgId ? null : msgId;
                renderMessages(false);
              }
            };
            if (canReact) {
              tapTimer = setTimeout(() => {
                activeTapTimers.delete(tapTimer);
                tapTimer = null;
                lastTapAt = 0;
                runSingleTap();
              }, 295);
              activeTapTimers.add(tapTimer);
            } else {
              lastTapAt = 0;
              runSingleTap();
            }
          });

          b.addEventListener('contextmenu', (e) => {
            e.preventDefault();
            e.stopPropagation();
            clearHold();
            clearPendingTap();
            openFloatingReactionMenu(targetMsg, b, { includeActions: true });
          });
        });

        scrollEl.querySelectorAll('[data-borrow-action]').forEach((btn) => {
          btn.addEventListener('pointerdown', (e) => e.stopPropagation());
          btn.addEventListener('click', async (e) => {
            e.stopPropagation();
            const reqId = btn.dataset.borrowReqId || '';
            const act = btn.dataset.borrowAction || '';
            if (!reqId || busyBorrowIds.has(reqId)) return;
            busyBorrowIds.add(reqId);
            renderMessages(false);
            try {
              if (act === 'accept' || act === 'decline') {
                const updated = await respondToBorrowRequest(reqId, act === 'accept', loadLocalProfile());
                borrowReqMap.set(reqId, updated);
                showToast(
                  act === 'accept'
                    ? localizedText(lang, 'Ödünç isteği onaylandı!', 'Borrow request approved!')
                    : localizedText(lang, 'Ödünç isteği reddedildi.', 'Borrow request declined.')
                );
                await pollOnce(true);
              } else if (act === 'withdraw') {
                const updated = await cancelBorrowRequest(reqId);
                borrowReqMap.set(reqId, updated);
                showToast(localizedText(lang, 'Ödünç isteği geri çekildi.', 'Borrow request withdrawn.'));
              } else if (act === 'return') {
                const updated = await markBorrowReturned(reqId);
                borrowReqMap.set(reqId, updated);
                showToast(localizedText(lang, 'İade edildi olarak işaretlendi.', 'Marked as returned.'));
              }
            } catch (err) {
              showToast(sanitizeErrorMessage(err));
            } finally {
              busyBorrowIds.delete(reqId);
              if (!closed) renderMessages(false);
            }
          });
        });

        scrollEl.querySelectorAll('[data-borrow-zoom], [data-borrow-zoom-msg]').forEach((btn) => {
          btn.addEventListener('pointerdown', (e) => e.stopPropagation());
          btn.addEventListener('click', (e) => {
            e.stopPropagation();
            const img = btn.querySelector('img');
            if (img?.src) openZoomablePhotoLightbox({ photos: [img.src], lang });
          });
        });

        scrollEl.querySelectorAll('[data-dm-open-post]').forEach((el) => {
          el.addEventListener('click', (e) => {
            // Pointer taps are handled by unified gesture recognizer; keep keyboard click working
            if (e.detail !== 0) {
              e.stopPropagation();
              return;
            }
            e.stopPropagation();
            origClose();
            onOpenSinglePost?.(el.dataset.dmOpenPost, el.dataset.dmOpenOwner || '');
          });
        });

        scrollEl.querySelectorAll('[data-dm-zoom-img]').forEach((button) => {
          const message = messages.find((m) => m.msgId === button.dataset.dmZoomImg);
          const image = button.querySelector('img');
          const setRatio = () => {
            if (!image.naturalHeight) return;
            button.style.aspectRatio = Math.min(2.22, Math.max(1.21, image.naturalWidth / image.naturalHeight));
          };
          if (image.complete) setRatio();
          else image.addEventListener('load', setRatio, { once: true });
          button.addEventListener('click', (event) => {
            // Pointer taps are handled by unified gesture recognizer; keep keyboard activation working
            if (event.detail !== 0) {
              event.stopPropagation();
              return;
            }
            event.stopPropagation();
            if (!event.defaultPrevented && message) {
              openDmPhotoPreview(openModal, image.src, message.msgId, lang, button);
            }
          });
        });
        scrollEl.querySelectorAll('[data-dm-play-vid]').forEach((btn) => btn.addEventListener('click', async (e) => {
          e.stopPropagation();
          btn.disabled = true;
          const mid = btn.dataset.dmPlayVid;
          const box = scrollEl.querySelector(`[data-dm-vid-mount="${CSS.escape(mid)}"]`);
          try {
            const url = await loadDmVideoBlobUrl(conv.convId, mid, Number(btn.dataset.dmChunks || 0), btn.dataset.dmMime);
            if (box) box.innerHTML = `<video src="${escHtml(url)}" controls playsinline autoplay style="width:100%; max-height:200px; border-radius:8px; background:#000;"></video>`;
            btn.classList.add('hidden');
          } catch (err) {
            btn.disabled = false;
            showToast(sanitizeErrorMessage(err));
          }
        }));
        scrollEl.querySelectorAll('[data-dm-voice]').forEach((controls) => {
          const id = controls.dataset.dmVoice;
          controls.addEventListener('pointerdown', (event) => event.stopPropagation());
          controls.addEventListener('click', (event) => event.stopPropagation());
          controls.querySelector('[data-dm-audio-play]').addEventListener('click', () => toggleVoice(id));
          controls.querySelector('[data-dm-audio-seek]').addEventListener('input', (event) => {
            if (playback?.id === id) playback.audio.currentTime = Number(event.target.value);
          });
          controls.querySelector('[data-dm-audio-speed]').addEventListener('click', (event) => {
            const previous = speedMap.get(id) || 1;
            const next = previous === 1 ? 1.5 : previous === 1.5 ? 2 : 1;
            speedMap.set(id, next);
            event.currentTarget.textContent = `${next}x`;
            if (playback?.id === id) playback.audio.playbackRate = next;
          });
          if (playback?.id === id) updateVoiceControls(id);
        });
        if (scrollBottom) scrollEl.scrollTop = scrollEl.scrollHeight;
        else scrollEl.scrollTop = prevScrollTop;
      };

      const renderGifDrawer = () => {
        if (!gifMount) return;
        if (!showGifs || !conv) { gifMount.innerHTML = ''; return; }
        const presets = getGifPresets();
        gifMount.innerHTML = `
          <div class="card" style="padding:8px; display:flex; flex-direction:column; gap:8px;">
            <div class="gif-drawer">
              ${presets.map((g) => `<button type="button" class="gif-preset-btn" data-dmgif-id="${escHtml(g.id)}"><img src="${escHtml(g.dataUrl)}" alt="${escHtml(g.label)}" /></button>`).join('')}
            </div>
            <div style="display:flex; gap:6px;">
              <input type="url" class="input-field" id="dmExtGifInput" placeholder="Tenor / Giphy HTTPS linki" style="flex:1;" />
              <button type="button" class="btn-primary btn-sm" id="dmExtGifSendBtn">GIF</button>
            </div>
          </div>
        `;
        gifMount.querySelectorAll('[data-dmgif-id]').forEach((b) => b.addEventListener('click', async () => {
          const g = presets.find((p) => p.id === b.dataset.dmgifId);
          if (!g || sending) return;
          showGifs = false; renderGifDrawer(); sending = true;
          try {
            const res = await sendMessage({ conv, msgType: 'gif', mediaBase64: g.dataUrl });
            conv = res.conversation; messages = [...messages.filter((x) => x.msgId !== res.message.msgId), res.message];
            renderMessages(true); renderComposer();
          } catch (err) { showToast(sanitizeErrorMessage(err)); }
          sending = false;
        }));
        gifMount.querySelector('#dmExtGifSendBtn')?.addEventListener('click', async () => {
          if (sending) return;
          const raw = gifMount.querySelector('#dmExtGifInput')?.value || '';
          if (!isSafeExternalGifUrl(raw)) { showToast(localizedText(lang, 'Sadece Tenor/Giphy HTTPS linki', 'Tenor/Giphy HTTPS only')); return; }
          showGifs = false; renderGifDrawer(); sending = true;
          try {
            const res = await sendMessage({ conv, msgType: 'gif', mediaUrl: raw.trim() });
            conv = res.conversation; messages = [...messages.filter((x) => x.msgId !== res.message.msgId), res.message];
            renderMessages(true); renderComposer();
          } catch (err) { showToast(sanitizeErrorMessage(err)); }
          sending = false;
        });
      };

      const renderComposer = () => {
        if (!compMount || !conv) return;
        if (isBlockedByMe || hasBlockedMe) {
          compMount.innerHTML = `<div class="dm-composer-bar muted-note" style="text-align:center;">${isBlockedByMe ? localizedText(lang, 'Bu kullanıcıyı engelledin.', 'User blocked.') : localizedText(lang, 'Bu kullanıcıya mesaj gönderilemez.', 'Messaging unavailable.')}</div>`;
          return;
        }
        if (conv.status === 'request' && conv.recipientUid === myUid) {
          compMount.innerHTML = `<div class="dm-composer-bar muted-note" style="text-align:center;">${localizedText(lang, 'Yanıtlamak için yukarıdan isteği kabul et.', 'Accept the request above to reply.')}</div>`;
          return;
        }
        if (isConvRequestLocked(conv, myUid) || conv.status === 'declined') {
          compMount.innerHTML = `<div class="dm-composer-bar muted-note" style="text-align:center;">${conv.status === 'declined' ? localizedText(lang, 'İstek reddedildi.', 'Request declined.') : localizedText(lang, '3 mesaj isteği hakkını doldurdun. Karşı taraf isteği kabul edene kadar yeni mesaj gönderemezsin.', "You've used all 3 message requests. Wait for acceptance before sending more.")}</div>`;
          return;
        }

        if (isRecording) {
          compMount.innerHTML = `
            <div class="dm-composer-bar">
              <div class="dm-rec-pill">
                <span id="dmRecLabel">Ses kaydediliyor... 0:${String(recSeconds).padStart(2, '0')} / 0:35</span>
                <div style="display:flex; gap:6px;">
                  <button type="button" class="btn-icon-ghost" id="dmRecCancelBtn" style="color:var(--danger-vivid, #DC2626);">${svgIcon('close', 18)}</button>
                  <button type="button" class="btn-icon-ghost" id="dmRecSendBtn" style="color:var(--accent);">${svgIcon('send', 18)}</button>
                </div>
              </div>
            </div>
          `;
          compMount.querySelector('#dmRecCancelBtn')?.addEventListener('click', () => stopRec(false));
          compMount.querySelector('#dmRecSendBtn')?.addEventListener('click', () => stopRec(true));
          return;
        }

        const remReq = remainingRequestMessages(conv, myUid);
        compMount.innerHTML = `
          <div class="dm-composer-bar">
            ${conv.status === 'request' && conv.requesterUid === myUid ? `<div class="accent-note" id="dmRequestQuotaNote" style="font-size:11px;">${localizedText(lang, `Takip etmediğin kişiye onaylayana kadar en fazla 3 mesaj gönderebilirsin (Kalan hak: ${remReq}/${DM_MAX_REQUEST_MESSAGES}).`, `Non-follower chat: up to 3 request messages until accepted (${remReq}/${DM_MAX_REQUEST_MESSAGES} left).`)}</div>` : ''}
            <div class="dm-composer-row">
              <button type="button" class="btn-icon-ghost" id="dmCamPhotoBtn" title="Foto Çek">${svgIcon('camera', 19)}</button>
              <button type="button" class="btn-icon-ghost" id="dmGalPhotoBtn" title="Foto Seç">${svgIcon('photoLibrary', 19)}</button>
              <button type="button" class="btn-icon-ghost" id="dmCamVidBtn" title="Video Çek">${svgIcon('videocam', 19)}</button>
              <button type="button" class="btn-icon-ghost" id="dmGalVidBtn" title="Video Seç">${svgIcon('videoLibrary', 19)}</button>
              <button type="button" class="btn-icon-ghost" id="dmGifToggleBtn" title="GIF" style="color:var(--accent);">${svgIcon('gif', 22)}</button>
            </div>
            <div class="dm-composer-row">
              <button type="button" class="btn-icon-ghost" id="dmMicBtn" title="Sesli Mesaj" style="color:var(--accent);">${svgIcon('mic', 20)}</button>
              <input type="text" class="input-field" id="dmTextInput" placeholder="${localizedText(lang, 'Mesaj yaz...', 'Message...')}" maxlength="1000" style="flex:1;" />
              <button type="button" class="btn-primary btn-sm" id="dmSendBtn">${svgIcon('send', 16)}</button>
            </div>
          </div>
        `;

        const txtEl = compMount.querySelector('#dmTextInput');
        txtEl?.addEventListener('input', () => {
          if (!conv?.convId) return;
          clearTimeout(typingTimer);
          if (txtEl.value.trim()) {
            setChatActivityState(conv.convId, 'typing');
            typingTimer = setTimeout(() => setChatActivityState(conv.convId, 'idle'), 3500);
          } else {
            setChatActivityState(conv.convId, 'idle');
          }
        });

        const sendTextMsg = async () => {
          const val = (txtEl?.value || '').trim();
          if (!val || sending) return;
          const acceptedCg = await ensureCommunityGuidelinesConsent({ openModal, showToast, lang });
          if (!acceptedCg) return;
          txtEl.value = '';
          sending = true;
          try {
            const res = await sendMessage({ conv, msgType: 'text', text: val });
            conv = res.conversation;
            messages = [...messages.filter((x) => x.msgId !== res.message.msgId), res.message];
            setChatActivityState(conv.convId, 'idle');
            renderMessages(true);
            renderComposer();
          } catch (err) {
            txtEl.value = val;
            showToast(sanitizeErrorMessage(err));
          } finally {
            sending = false;
          }
        };
        compMount.querySelector('#dmSendBtn')?.addEventListener('click', sendTextMsg);
        txtEl?.addEventListener('keydown', (e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); sendTextMsg(); } });
        compMount.querySelector('#dmGifToggleBtn')?.addEventListener('click', () => { showGifs = !showGifs; renderGifDrawer(); });

        const handlePhotoPick = async (inputId, activityBefore) => {
          if (sending) return;
          sending = true;
          setChatActivityState(conv.convId, activityBefore);
          try {
            const files = await pickFilesFromInput(inputId);
            const f = files[0];
            if (!f) return;
            setChatActivityState(conv.convId, 'uploading_photo');
            const dataUrl = await preparePhotoDataUrlForDm(f);
            const res = await sendMessage({
              conv,
              msgType: 'photo',
              mediaBase64: dataUrl,
              mediaMime: 'image/jpeg',
              lang,
              onStatus: (msg) => showToast(msg)
            });
            conv = res.conversation;
            messages = [...messages.filter((x) => x.msgId !== res.message.msgId), res.message];
            renderMessages(true);
            renderComposer();
          } catch (err) {
            showToast(sanitizeErrorMessage(err));
          } finally {
            setChatActivityState(conv.convId, 'idle');
            sending = false;
          }
        };
        compMount.querySelector('#dmCamPhotoBtn')?.addEventListener('click', () => handlePhotoPick('dmPhotoCamInput', 'capturing_photo'));
        compMount.querySelector('#dmGalPhotoBtn')?.addEventListener('click', () => handlePhotoPick('dmPhotoGalInput', 'uploading_photo'));

        const handleVideoPick = async (inputId) => {
          if (sending) return;
          sending = true;
          setChatActivityState(conv.convId, 'capturing_photo');
          try {
            const files = await pickFilesFromInput(inputId);
            const vf = files[0];
            if (!vf) return;
            if (vf.size > 7500000) { showToast(localizedText(lang, 'Video boyutu max 7.5 MB olabilir', 'Video max size 7.5 MB')); return; }
            await validateUploadedVideoFile(vf);
            setChatActivityState(conv.convId, 'uploading_photo');
            const res = await sendMessage({
              conv,
              msgType: 'video',
              videoFile: vf,
              lang,
              onStatus: (msg) => showToast(msg)
            });
            conv = res.conversation;
            messages = [...messages.filter((x) => x.msgId !== res.message.msgId), res.message];
            renderMessages(true);
            renderComposer();
          } catch (err) {
            showToast(sanitizeErrorMessage(err));
          } finally {
            setChatActivityState(conv.convId, 'idle');
            sending = false;
          }
        };
        compMount.querySelector('#dmCamVidBtn')?.addEventListener('click', () => handleVideoPick('dmVideoCamInput'));
        compMount.querySelector('#dmGalVidBtn')?.addEventListener('click', () => handleVideoPick('dmVideoGalInput'));
        compMount.querySelector('#dmMicBtn')?.addEventListener('click', startRec);
      };

      const startRec = async () => {
        if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') {
          showToast(localizedText(lang, 'Tarayıcın ses kaydını desteklemiyor', 'Voice recording unsupported in this browser'));
          return;
        }
        if (requestingMic || isRecording || sending) return;
        requestingMic = true;
        try {
          recStream = await navigator.mediaDevices.getUserMedia({ audio: { channelCount: 1 } });
          if (closed) {
            recStream.getTracks().forEach((track) => track.stop());
            recStream = null;
            return;
          }
          playback?.audio.pause();
          const mime = ['audio/mp4;codecs=mp4a.40.2', 'audio/mp4', 'audio/webm;codecs=opus', 'audio/ogg;codecs=opus']
            .find((type) => MediaRecorder.isTypeSupported?.(type)) || '';
          mediaRec = mime ? new MediaRecorder(recStream, { mimeType: mime, audioBitsPerSecond: 24000 }) : new MediaRecorder(recStream);
          const recorder = mediaRec;
          recChunks = [];
          recSeconds = 0;
          mediaRec.ondataavailable = (ev) => { if (ev.data?.size > 0) recChunks.push(ev.data); };
          mediaRec.onstop = () => {
            if (!closed && mediaRec === recorder) stopRec(false);
          };
          mediaRec.start();
          recordingStartedAt = performance.now();
          isRecording = true;
          setChatActivityState(conv.convId, 'recording_audio');
          renderComposer();
          recTimer = setInterval(() => {
            recSeconds = Math.floor((performance.now() - recordingStartedAt) / 1000);
            const lbl = modalEl.querySelector('#dmRecLabel');
            if (lbl) lbl.textContent = `Ses kaydediliyor... 0:${String(recSeconds).padStart(2, '0')} / 0:35`;
            if (conv?.convId && recSeconds % 3 === 0) setChatActivityState(conv.convId, 'recording_audio');
            if (recSeconds >= 35) stopRec(true);
          }, 1000);
        } catch {
          recStream?.getTracks().forEach((track) => track.stop());
          mediaRec = null;
          recStream = null;
          isRecording = false;
          showToast(localizedText(lang, 'Ses kaydı başlatılamadı', 'Could not start recording'));
        } finally {
          requestingMic = false;
        }
      };

      const stopRec = (sendIt) => {
        clearInterval(recTimer);
        recTimer = null;
        isRecording = false;
        const dur = Math.min(35, Math.max(1, Math.round((performance.now() - recordingStartedAt) / 1000)));
        const rec = mediaRec;
        const stream = recStream;
        mediaRec = null;
        recStream = null;
        if (!rec) {
          stream?.getTracks()?.forEach((t) => t.stop());
          renderComposer();
          return;
        }
        sending = true;
        renderComposer();
        rec.onstop = async () => {
          stream?.getTracks()?.forEach((t) => t.stop());
          try {
            if (!sendIt || closed) return;
            if (!recChunks.length) throw new Error(localizedText(lang, 'Ses kaydı boş', 'Recording is empty'));
            const raw = new Blob(recChunks, { type: recChunks[0].type || rec.mimeType });
            const blob = await prepareDmRecording(raw);
            const dataUrl = await new Promise((resolve, reject) => {
              const reader = new FileReader();
              reader.onload = () => resolve(String(reader.result));
              reader.onerror = reader.onabort = () => reject(new Error(localizedText(lang, 'Ses kaydı okunamadı', 'Could not read recording')));
              reader.readAsDataURL(blob);
            });
            if (closed) return;
            const res = await sendMessage({ conv, msgType: 'audio', mediaBase64: dataUrl, mediaMime: blob.type.split(';')[0], mediaDurationSec: dur });
            if (closed) return;
            conv = res.conversation;
            messages = [...messages.filter((x) => x.msgId !== res.message.msgId), res.message];
            renderMessages(true);
          } catch (err) {
            if (!closed) showToast(sanitizeErrorMessage(err));
          } finally {
            sending = false;
            recChunks = [];
            if (!closed) {
              setChatActivityState(conv?.convId, 'idle');
              renderComposer();
            }
          }
        };
        try {
          rec.stop();
        } catch {
          stream?.getTracks()?.forEach((track) => track.stop());
          sending = false;
          setChatActivityState(conv?.convId, 'idle');
          renderComposer();
          if (sendIt) showToast(localizedText(lang, 'Ses kaydı okunamadı', 'Could not read recording'));
        }
      };

      const pollOnce = async (scrollBottom = false) => {
        if (!conv || closed || polling || document.hidden) return;
        polling = true;
        pollCycleCount += 1;
        const shouldCheckBlock = !scrollBottom && (pollCycleCount % 4 === 0);
        const previousConv = conv;
        const prevBlocked = isBlockedByMe || hasBlockedMe;
        const snapshot = messages;
        const prevReactionsFp = reactionsFingerprint(reactionsByMsgId);
        const prevPinsFp = pinsFingerprint(getActiveDmPins());
        try {
          const [latestConv, msgs, fetchedReactions, fetchedPins, pPres, pAct, pairBlocked] = await Promise.all([
            refreshConversation(previousConv.convId),
            fetchMessages(previousConv.convId).catch((err) => { if (scrollBottom) throw err; return snapshot; }),
            fetchReactions(previousConv.convId).catch(() => null),
            fetchDmPins(previousConv.convId).catch(() => null),
            fetchUserPresence(partnerUid),
            fetchPartnerActivityState(previousConv.convId, partnerUid),
            shouldCheckBlock ? fetchPairBlockStatus(partnerUid).catch(() => null) : Promise.resolve(null)
          ]);
          if (closed) return;
          if (latestConv && conv === previousConv) conv = latestConv;
          presence = pPres;
          partnerActivity = pAct;
          if (pairBlocked) {
            isBlockedByMe = Boolean(pairBlocked.isBlockedByMe);
            hasBlockedMe = Boolean(pairBlocked.hasBlockedMe);
          }
          const nowBlocked = isBlockedByMe || hasBlockedMe;
          const grew = messages === snapshot && msgs.length > snapshot.length;
          const changed = messages === snapshot && (msgs.length !== snapshot.length || msgs.some((next, index) => {
            const previous = snapshot[index];
            return next.msgId !== previous.msgId || next.editedAtMs !== previous.editedAtMs || next.isDeleted !== previous.isDeleted;
          }));
          if (changed) messages = msgs;
          if (activeOverlayMsgId && (nowBlocked || messages.some((m) => m.msgId === activeOverlayMsgId && m.isDeleted))) {
            dismissReactionOverlay();
          }
          let reactionsChanged = false;
          if (Array.isArray(fetchedReactions)) {
            const nextReactions = mergeServerReactions(
              fetchedReactions,
              reactionsByMsgId,
              reactionTracker.pendingMsgIds(),
              myUid
            );
            reactionsChanged = reactionsFingerprint(nextReactions) !== prevReactionsFp;
            reactionsByMsgId = nextReactions;
          }
          let pinsChanged = false;
          if (Array.isArray(fetchedPins) && !pinMutationBusy && !unpinningMsgId) {
            dmPins = fetchedPins;
            pinClockMs = Date.now();
            pinsChanged = pinsFingerprint(getActiveDmPins()) !== prevPinsFp;
          }
          const prevBorrowFp = borrowFingerprint();
          const borrowIds = messages
            .filter((m) => (m.msgType === 'borrow_request' || m.msgType === 'borrow_response') && m.sharedPostId)
            .map((m) => m.sharedPostId);
          if (borrowIds.length) {
            const fetchedBorrows = await fetchBorrowRequestsByIds(borrowIds).catch(() => new Map());
            fetchedBorrows.forEach((v, k) => borrowReqMap.set(k, v));
          }
          const borrowChanged = borrowFingerprint() !== prevBorrowFp;
          const conversationToMark = conv;
          const marked = await markConversationRead(conversationToMark);
          if (closed) return;
          if (conv === conversationToMark) conv = marked;
          renderHeader();
          if (pinsChanged || prevBlocked !== nowBlocked || previousConv.status !== conv.status || scrollBottom) {
            renderPinnedBanner();
          }
          if (prevBlocked !== nowBlocked) {
            renderComposer();
          }
          if (scrollBottom || changed || borrowChanged || pinsChanged || prevBlocked !== nowBlocked || previousConv.status !== conv.status ||
              convPartnerLastRead(previousConv, myUid) !== convPartnerLastRead(conv, myUid)) {
            renderMessages(scrollBottom || grew);
          } else if (reactionsChanged) {
            messages.forEach((m) => updateBubbleReactionPill(m.msgId));
          }
          if (convHasUnread(conversationToMark, myUid)) onUnreadChanged?.();
        } finally {
          polling = false;
        }
      };

      const toggleMuteAction = () => {
        isMuted = !isMuted;
        setConversationMuted(partnerUid, isMuted);
        renderHeader();
        onUnreadChanged?.();
        showToast(isMuted ? localizedText(lang, 'Sohbet sessize alındı', 'Muted') : localizedText(lang, 'Sohbet bildirimleri açıldı', 'Unmuted'));
      };
      muteBtn?.addEventListener('click', toggleMuteAction);
      modalEl.querySelector('#dmChatMoreBtn')?.addEventListener('click', (e) => {
        e.stopPropagation();
        dropdown?.classList.toggle('hidden');
      });
      modalEl.addEventListener('click', () => dropdown?.classList.add('hidden'));
      modalEl.querySelector('#dmActViewProfile')?.addEventListener('click', () => { dropdown?.classList.add('hidden'); origClose(); onOpenPublicProfile?.(partnerUid, false); });
      modalEl.querySelector('#dmActToggleMute')?.addEventListener('click', () => { dropdown?.classList.add('hidden'); toggleMuteAction(); });
      modalEl.querySelector('#dmActToggleBlock')?.addEventListener('click', async () => {
        dropdown?.classList.add('hidden');
        try {
          if (isBlockedByMe) { await unblockUser(partnerUid); isBlockedByMe = false; }
          else { await blockUser(partnerUid); isBlockedByMe = true; }
          renderHeader(); renderPinnedBanner(); renderMessages(false); renderComposer();
        } catch (err) { showToast(sanitizeErrorMessage(err)); }
      });

      onBorrowUpdated = (ev) => {
        if (closed) return;
        const req = ev?.detail?.request;
        if (req?.reqId) {
          borrowReqMap.set(req.reqId, req);
          renderMessages(false);
        }
      };
      window.addEventListener('dolabim-borrow-updated', onBorrowUpdated);

      getOrCreateConversation(partnerUid).then(async (summary) => {
        if (closed) return;
        myUid = getStoredUid() || myUid;
        conv = summary.conversation;
        partner = summary.partner;
        presence = summary.partnerPresence;
        isBlockedByMe = summary.isBlockedByMe;
        hasBlockedMe = summary.hasBlockedMe;
        isMuted = summary.isMuted;
        renderHeader();
        await pollOnce(true);
        if (closed) return;
        renderComposer();
        pollTimer = setInterval(() => pollOnce(false).catch(() => {}), 2500);
      }).catch((err) => {
        if (closed) return;
        if (err?.code === 'USERNAME_REQUIRED' || String(err?.message || '').startsWith('USERNAME_REQUIRED:')) {
          origClose();
          requireUsernameOrPrompt({ openModal, showToast, lang, appState, photoMap, onProfileUpdated });
        } else if (scrollEl) {
          scrollEl.innerHTML = `<div class="card muted-note" style="color:var(--danger-vivid, #DC2626);">${escHtml(sanitizeErrorMessage(err))}</div>`;
        }
      });
    }
  });
}

export async function openReplyPostInDmModal(ctx) {
  const { post, openModal, showToast, lang = 'TR', S, appState, photoMap, pickFilesFromInput, onProfileUpdated, onSentOpenChat } = ctx;
  const ok = await requireUsernameOrPrompt(
    { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
    localizedText(lang, 'Özel mesajla yanıtlamak için önce kullanıcı adı oluşturmalısın.', 'Create a username before sending private replies.')
  );
  if (!ok) return;
  let photoBase64 = '';
  let busy = false;
  const st = S();

  openModal({
    title: localizedText(lang, 'Özel Sohbetten Yanıtla', 'Reply in Private Chat'),
    bodyHtml: `
      <div class="card" style="background:var(--secondary); display:flex; flex-direction:column; gap:4px; margin-bottom:10px;">
        <strong style="font-size:12px; color:var(--accent);">@${escHtml(post.ownerUsername || post.ownerDisplayName || 'kullanici')}</strong>
        ${post.caption ? `<span style="font-size:12.5px;">${escHtml(post.caption.slice(0, 140))}</span>` : ''}
      </div>
      <textarea id="prText" class="input-field" rows="3" maxlength="1000" placeholder="${localizedText(lang, 'Yanıtını yaz (isteğe bağlı)...', 'Write your reply...')}"></textarea>
      <div class="btn-row" style="margin-top:8px;">
        <button type="button" class="btn-secondary btn-sm" id="prCamBtn">${svgIcon('photoCamera', 15)} ${localizedText(lang, 'Kamera', 'Camera')}</button>
        <button type="button" class="btn-secondary btn-sm" id="prGalBtn">${svgIcon('photoLibrary', 15)} ${localizedText(lang, 'Galeri', 'Gallery')}</button>
      </div>
      <div id="prPhotoBadge" class="accent-note" style="font-size:12px; margin-top:6px;"></div>
    `,
    footerHtml: `
      <div class="btn-row" style="width:100%;">
        <button type="button" class="btn-secondary btn-sm" id="prCancel">${escHtml(st.close)}</button>
        <button type="button" class="btn-primary btn-sm" id="prSend">${localizedText(lang, 'Gönder', 'Send')}</button>
      </div>
    `,
    onMount: (close, modalEl) => {
      const badge = modalEl.querySelector('#prPhotoBadge');
      modalEl.querySelector('#prCancel')?.addEventListener('click', close);
      const pick = async (id) => {
        try {
          const files = await pickFilesFromInput(id);
          if (!files[0]) return;
          photoBase64 = await preparePhotoDataUrlForDm(files[0]);
          if (badge) badge.textContent = localizedText(lang, 'Fotoğraf eklendi', 'Photo attached');
        } catch (error) {
          showToast(sanitizeErrorMessage(error));
        }
      };
      modalEl.querySelector('#prCamBtn')?.addEventListener('click', () => pick('dmPostReplyCamInput'));
      modalEl.querySelector('#prGalBtn')?.addEventListener('click', () => pick('dmPostReplyGalInput'));
      modalEl.querySelector('#prSend')?.addEventListener('click', async () => {
        if (busy) return;
        const txt = (modalEl.querySelector('#prText')?.value || '').trim();
        if (!txt && !photoBase64) { showToast(localizedText(lang, 'Metin veya fotoğraf ekle', 'Add text or photo')); return; }
        busy = true;
        const sendBtn = modalEl.querySelector('#prSend');
        const origSendText = sendBtn ? sendBtn.textContent : '';
        if (sendBtn) sendBtn.disabled = true;
        try {
          const sum = await getOrCreateConversation(post.ownerUid);
          await sendMessage({
            conv: sum.conversation,
            msgType: 'post_reply',
            text: txt,
            mediaBase64: photoBase64,
            mediaMime: photoBase64 ? 'image/jpeg' : '',
            sharedPost: post,
            lang,
            onStatus: (msg) => {
              if (sendBtn) sendBtn.textContent = msg;
            }
          });
          showToast(localizedText(lang, 'Özel sohbete gönderildi!', 'Sent in private chat!'));
          close();
          onSentOpenChat?.(post.ownerUid);
        } catch (err) {
          showToast(sanitizeErrorMessage(err));
          busy = false;
          if (sendBtn) {
            sendBtn.disabled = false;
            sendBtn.textContent = origSendText;
          }
        }
      });
    }
  });
}

export async function openForwardPostToDmModal(ctx) {
  const { post, openModal, showToast, lang = 'TR', S, appState, photoMap, onProfileUpdated } = ctx;
  const ok = await requireUsernameOrPrompt(
    { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
    localizedText(lang, 'Gönderiyi sohbette iletmek için önce kullanıcı adı oluşturmalısın.', 'Create a username before forwarding posts.')
  );
  if (!ok) return;
  const myUid = getStoredUid();
  let targets = [];
  let timer = null;
  let searchSeq = 0;

  openModal({
    title: localizedText(lang, 'Sohbette Gönder', 'Send in Chat'),
    onClose: () => {
      clearTimeout(timer);
      searchSeq += 1;
    },
    bodyHtml: `
      <input type="text" class="input-field" id="fwNoteInput" placeholder="${localizedText(lang, 'Not ekle (isteğe bağlı)...', 'Add note...')}" maxlength="400" />
      <input type="text" class="input-field" id="fwSearchInput" placeholder="${localizedText(lang, '@kullanıcı ara...', 'Search @username...')}" style="margin-top:8px;" />
      <div id="fwTargetsMount" style="display:flex; flex-direction:column; gap:6px; margin-top:10px; max-height:280px; overflow-y:auto;">
        <div class="muted-note" style="text-align:center; padding:16px;">${localizedText(lang, 'Yükleniyor...', 'Loading...')}</div>
      </div>
    `,
    footerHtml: `<button type="button" class="btn-secondary" id="fwCloseBtn" style="width:100%;">${escHtml(S().close)}</button>`,
    onMount: async (close, modalEl) => {
      modalEl.querySelector('#fwCloseBtn')?.addEventListener('click', close);
      const box = modalEl.querySelector('#fwTargetsMount');
      const noteEl = modalEl.querySelector('#fwNoteInput');
      const searchEl = modalEl.querySelector('#fwSearchInput');

      const drawTargets = () => {
        if (!box) return;
        box.innerHTML = targets.length === 0
          ? `<div class="muted-note" style="text-align:center; padding:14px;">${localizedText(lang, 'Kullanıcı bulunamadı.', 'No users found.')}</div>`
          : targets.map((u) => `
            <div class="card" data-fw-uid="${escHtml(u.uid)}" style="padding:8px 10px; display:flex; align-items:center; justify-content:space-between; gap:8px; cursor:pointer;">
              <div style="display:flex; align-items:center; gap:8px; min-width:0;">
                ${avatarCircleHtml(u.avatarBase64, u.username || u.displayName, 34)}
                <div style="min-width:0;">
                  <strong style="font-size:13px; display:block;">${escHtml(u.displayName || `@${u.username}`)}</strong>
                  ${u.username ? `<span class="muted-note" style="font-size:11px;">@${escHtml(u.username)}</span>` : ''}
                </div>
              </div>
              <span class="accent-note" style="font-size:12px; font-weight:700;">${localizedText(lang, 'Gönder', 'Send')}</span>
            </div>
          `).join('');
        box.querySelectorAll('[data-fw-uid]').forEach((row) => row.addEventListener('click', async () => {
          const uid = row.dataset.fwUid;
          row.style.pointerEvents = 'none';
          try {
            const sum = await getOrCreateConversation(uid);
            await sendMessage({ conv: sum.conversation, msgType: 'shared_post', text: noteEl?.value || '', sharedPost: post });
            showToast(localizedText(lang, 'Gönderi iletildi!', 'Post sent!'));
            close();
          } catch (err) {
            row.style.pointerEvents = '';
            showToast(sanitizeErrorMessage(err));
          }
        }));
      };

      const [convs, fol] = await Promise.all([
        fetchMyConversations().catch(() => []),
        myUid ? fetchFollowList(myUid, false).catch(() => []) : Promise.resolve([])
      ]);
      if (!modalEl.isConnected) return;
      const uniq = new Map();
      convs.filter((c) => !c.isBlockedByMe && !c.hasBlockedMe).forEach((c) => uniq.set(c.partner.uid, c.partner));
      fol.forEach((u) => { if (!uniq.has(u.uid)) uniq.set(u.uid, u); });
      targets = [...uniq.values()];
      drawTargets();

      searchEl?.addEventListener('input', () => {
        const q = (searchEl.value || '').trim();
        clearTimeout(timer);
        if (q.length < 2) {
          searchSeq += 1;
          targets = [...uniq.values()];
          drawTargets();
          return;
        }
        const seq = ++searchSeq;
        timer = setTimeout(async () => {
          const found = await searchProfiles(q).catch(() => []);
          if (seq !== searchSeq || !modalEl.isConnected) return;
          targets = found.filter((u) => u.uid !== myUid);
          drawTargets();
        }, 250);
      });
    }
  });
}

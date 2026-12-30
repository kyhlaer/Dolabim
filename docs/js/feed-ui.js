// UI Rendering & Modals for Social Feed, Rich Media Composer/Editor, Comments+GIFs & Activity Heart (v1.43.278)

import { localizedText } from './constants.js';
import { svgIcon } from './icons.js';
import { santaHatBadgeHtml } from './winter-theme.js';
import { ensureFirebaseAuth, getStoredUid, trackFeature } from './analytics.js';
import { getGifPresets, isSafeExternalGifUrl, isSafeGifDataUrl } from './gif-library.js';
import {
  escHtml,
  safeImgSrc,
  sanitizeErrorMessage,
  validateUploadedVideoFile
} from './security.js';
import { fileToOrientedDataUrl } from './studio-processor.js';
import {
  acceptFollowRequest,
  fetchPendingFollowRequests,
  fetchProfileBundle,
  followUser,
  importRemoteGarmentLocally,
  isValidUsername,
  loadLocalProfile,
  unfollowOrCancel
} from './social.js';
import {
  acquireCommentLikeLock,
  addPostComment,
  adjustCommentCount,
  applyOptimisticCommentLike,
  buildCommentThreads,
  buildSortedCommentThreads,
  buildSharePostUrl,
  canEditPostCaption,
  clearCommentLikeSessionCaches,
  compressDataUrlForCloud,
  createSocialPost,
  deletePostComment,
  deleteSocialPost,
  editPostCaption,
  editRemainingMinutes,
  extractLeadingReplyMention,
  fetchCommentPin,
  fetchFeedPosts,
  fetchMyNotifications,
  fetchPostCommentCount,
  fetchPostCommentLikes,
  fetchPostComments,
  fetchPostLikeState,
  fetchPostLikers,
  fetchSavedPostsFresh,
  fetchSinglePost,
  formatCompactLikeCount,
  formatReplyPreviewSnippet,
  getCachedPostCommentLikes,
  getCommentLikeSessionGeneration,
  invalidateFeedBlockedCache,
  isCommentLikeInFlight,
  isCommentLikeNotification,
  isCommentReplyNotification,
  isCommentThreadExpanded,
  isPostSaved,
  loadPostVideoBlobUrl,
  loadSavedPostRefs,
  localizeNotificationSnippet,
  markAllNotificationsRead,
  markNotificationRead,
  pinPostComment,
  releaseCommentLikeLock,
  removeSavedPostRef,
  resolveCommentCount,
  resolveNotificationRoute,
  resolveRootCommentId,
  setCommentLike,
  SOCIAL_POST_KINDS,
  stripCommentLikePrefix,
  stripCommentReplyPrefix,
  togglePostLike,
  toggleSavedPost,
  unpinPostComment,
  updateCachedCommentLike
} from './social-feed.js';
import {
  BORROW_STATUS,
  extractBorrowItemNameFromPreview,
  fetchBorrowRequestsByIds,
  formatBorrowDurationLabel,
  formatBorrowNotificationCardMessage,
  formatBorrowStatusLabel,
  getCachedBorrowRequest,
  respondToBorrowRequest
} from './borrow-service.js';
import {
  fetchMyBanStatus,
  getCachedActiveBan,
  validateSocialImageFile
} from './safety-guard.js';
import {
  ensureCommunityGuidelinesConsent,
  openReportModal,
  renderBanBannerHtml
} from './safety-ui.js';
import {
  COMMENT_SORT_MODES,
  formatPinRemainingLabel,
  isPinActive,
  openPinDurationPickerModal
} from './pin-ui.js';
import { openZoomablePhotoLightbox } from './photo-lightbox.js';
import {
  avatarCircleHtml,
  bindLongPressElement,
  openAvatarZoomModal,
  profileIconButtonHtml,
  requireUsernameOrPrompt
} from './profile-ui.js';

const FEED_FILTERS = [
  { id: 'ALL', tr: 'Tümü', en: 'All' },
  { id: 'FOLLOWING', tr: 'Takip', en: 'Following' },
  { id: 'SAVED', tr: 'Kaydedilenler', en: 'Saved' },
  { id: 'outfit', tr: 'Kombin', en: 'Outfits' },
  { id: 'new_piece', tr: 'Yeni Parça', en: 'New Pieces' },
  { id: 'look', tr: 'Look', en: 'Looks' },
  { id: 'video', tr: 'Video', en: 'Videos' }
];

const PHOTO_EDITOR_FILTERS = [
  { id: 'original', tr: 'Orijinal', en: 'Original', css: 'none' },
  { id: 'warm', tr: 'Sıcak', en: 'Warm', css: 'sepia(0.24) saturate(1.18) brightness(1.03)' },
  { id: 'cool', tr: 'Soğuk', en: 'Cool', css: 'hue-rotate(12deg) saturate(0.92) brightness(1.02)' },
  { id: 'bw', tr: 'Siyah-Beyaz', en: 'B&W', css: 'grayscale(1) contrast(1.12)' },
  { id: 'vivid', tr: 'Canlı', en: 'Vivid', css: 'saturate(1.42) contrast(1.08)' },
  { id: 'editorial', tr: 'Editorial', en: 'Editorial', css: 'saturate(0.76) contrast(1.16)' }
];

let feedPostsCache = [];
let savedPostsCache = [];
let savedLoadedOnce = false;
let savedRequest = 0;
let feedLoadError = '';
let feedRequest = 0;
let feedLoadedOnce = false;
let feedActiveFilter = 'ALL';
const feedLikesCache = new Map();
const feedCommentsCountCache = new Map();

function getResolvedCommentCount(post) {
  if (!post) return 0;
  const cached = feedCommentsCountCache.has(post.postId) ? feedCommentsCountCache.get(post.postId) : null;
  return resolveCommentCount(post.commentCount, cached);
}

export function resetSocialFeedCaches() {
  feedPostsCache = [];
  savedPostsCache = [];
  savedLoadedOnce = false;
  savedRequest += 1;
  feedLoadError = '';
  feedRequest += 1;
  feedLoadedOnce = false;
  feedLikesCache.clear();
  feedCommentsCountCache.clear();
  clearCommentLikeSessionCaches();
  invalidateFeedBlockedCache();
}

function fmtSocialRel(ms) {
  if (!ms) return '';
  const diff = Math.max(0, Math.floor((Date.now() - ms) / 1000));
  if (diff < 60) return 'az önce';
  if (diff < 3600) return `${Math.floor(diff / 60)} dk`;
  if (diff < 86400) return `${Math.floor(diff / 3600)} sa`;
  return new Date(ms).toLocaleDateString('tr-TR', { day: '2-digit', month: 'short' });
}

function fileToDataUrl(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result || ''));
    reader.onerror = () => reject(new Error('Dosya okunamadı'));
    reader.readAsDataURL(file);
  });
}

function safeCommentMediaSrc(c) {
  if (c?.mediaUrl && isSafeExternalGifUrl(c.mediaUrl)) return c.mediaUrl;
  if (c?.mediaBase64 && (isSafeGifDataUrl(c.mediaBase64) || safeImgSrc(c.mediaBase64))) return c.mediaBase64;
  return '';
}

export function activityHeartButtonHtml(id, unreadCount = 0) {
  const cnt = Number(unreadCount) || 0;
  return `
    <button type="button" class="activity-heart-btn ${cnt > 0 ? 'has-unread' : ''}" id="${escHtml(id)}" title="Hareketler & Takip İstekleri" aria-label="Hareketler">
      ${svgIcon(cnt > 0 ? 'favoriteFilled' : 'favoriteBorder', 20)}
      ${cnt > 0 ? `<span class="activity-badge">${cnt > 9 ? '9+' : cnt}</span>` : ''}
    </button>
  `;
}

export function chatInboxButtonHtml(id, unreadCount = 0) {
  const cnt = Number(unreadCount) || 0;
  return `
    <button type="button" class="social-chat-btn ${cnt > 0 ? 'has-unread' : ''}" id="${escHtml(id)}" title="Sohbet" aria-label="Sohbet">
      ${svgIcon('chatForum', 19)}
      ${cnt > 0 ? `<span class="activity-badge">${cnt > 9 ? '9+' : cnt}</span>` : ''}
    </button>
  `;
}

// ==========================================
// 1) ACTIVITY HEART & FOLLOW REQUESTS MODAL
// ==========================================
export function openActivityHeartModal({
  openModal,
  showToast,
  lang = 'TR',
  S,
  appState = {},
  photoMap = new Map(),
  onProfileUpdated,
  onOpenPublicProfile,
  onOpenPost,
  onOpenDmUid,
  onUnreadUpdated
}) {
  trackFeature('notif_open');
  const st = S();
  openModal({
    title: localizedText(lang, 'Hareketler & Takip İstekleri', 'Activity & Follow Requests'),
    fullscreen: true,
    bodyHtml: `<div id="actMount" style="display:flex; flex-direction:column; gap:12px;"><div class="card muted-note" style="text-align:center; padding:26px;">${localizedText(lang, 'Yükleniyor...', 'Loading...')}</div></div>`,
    footerHtml: `<button type="button" class="btn-secondary" id="actCloseBtn" style="width:100%;">${escHtml(st.close)}</button>`,
    onMount: async (close, modalEl) => {
      modalEl.querySelector('#actCloseBtn')?.addEventListener('click', close);
      const mount = modalEl.querySelector('#actMount');
      const acceptedState = new Map();
      const borrowReqMap = new Map();
      const busyBorrowIds = new Set();

      const borrowStatusPillHtml = (status, ownerPerspective = false) => {
        const label = formatBorrowStatusLabel(status, ownerPerspective, lang);
        if (!label) return '';
        const iconName = status === BORROW_STATUS.ACCEPTED ? 'checkCircle'
          : (status === BORROW_STATUS.DECLINED || status === BORROW_STATUS.CANCELLED ? 'close'
            : (status === BORROW_STATUS.RETURNED ? 'checkCircle' : 'schedule'));
        return `<span class="borrow-status-pill is-${escHtml(status)}">${svgIcon(iconName, 12)} <span>${escHtml(label)}</span></span>`;
      };

      const renderNotifList = (reqs, notifs) => {
          const unread = notifs.filter((n) => !n.read).length;
          onUnreadUpdated?.(reqs.length + unread, reqs.length, unread);

          mount.innerHTML = `
            <div style="display:flex; justify-content:space-between; align-items:center;">
              <strong style="font-size:14px;">${localizedText(lang, `Takip İstekleri (${reqs.length})`, `Follow Requests (${reqs.length})`)}</strong>
              ${unread > 0 ? `<button type="button" class="btn-secondary btn-sm" id="actMarkReadBtn">${localizedText(lang, 'Tümünü Okundu Yap', 'Mark all read')}</button>` : ''}
            </div>

            ${reqs.length === 0 && acceptedState.size === 0 ? `
              <div class="card muted-note" style="font-size:12px;">${localizedText(lang, 'Bekleyen takip isteğin yok.', 'No pending follow requests.')}</div>
            ` : `
              <div style="display:flex; flex-direction:column; gap:8px;">
                ${[
                  ...reqs,
                  ...Array.from(acceptedState.values())
                    .map((v) => v?.user)
                    .filter((u) => u && !reqs.some((r) => r.uid === u.uid))
                ].map((u) => {
                  const acceptedInfo = acceptedState.get(u.uid);
                  return `
                    <div class="card" style="padding:10px; display:flex; align-items:center; gap:10px;">
                      <div data-act-user="${escHtml(u.uid)}" style="display:flex; align-items:center; gap:10px; flex:1; min-width:0; cursor:pointer;">
                        ${avatarCircleHtml(u.avatarBase64, u.username || u.displayName, 40)}
                        <div style="min-width:0;">
                          <strong style="font-size:13px; display:block;">${escHtml(u.displayName || u.username || 'Kullanıcı')}</strong>
                          <span class="muted-note" style="font-size:11px;">${u.username ? `@${escHtml(u.username)}` : ''}</span>
                        </div>
                      </div>
                      ${!acceptedInfo ? `
                        <button type="button" class="btn-secondary btn-sm" data-req-decline="${escHtml(u.uid)}">${localizedText(lang, 'Reddet', 'Decline')}</button>
                        <button type="button" class="btn-primary btn-sm" data-req-accept="${escHtml(u.uid)}">${localizedText(lang, 'Onayla', 'Accept')}</button>
                      ` : `
                        <button type="button" class="btn-secondary btn-sm" data-req-followback="${escHtml(u.uid)}" ${acceptedInfo.followedBack ? 'disabled' : ''}>
                          ${acceptedInfo.followedBack ? localizedText(lang, 'Takip Edildi', 'Following') : localizedText(lang, 'Geri Takip Et', 'Follow Back')}
                        </button>
                      `}
                    </div>
                  `;
                }).join('')}
              </div>
            `}

            <strong style="font-size:14px; margin-top:4px;">${localizedText(lang, `Bildirimler (${notifs.length})`, `Notifications (${notifs.length})`)}</strong>
            ${notifs.length === 0 ? `
              <div class="card muted-note" style="font-size:12px;">${localizedText(lang, 'Henüz yeni hareket yok.', 'No recent activity yet.')}</div>
            ` : `
              <div style="display:flex; flex-direction:column; gap:8px;">
                ${notifs.map((n) => {
                  const actor = n.fromUsername ? `@${n.fromUsername}` : (n.fromDisplayName || 'Kullanıcı');
                  if (n.type === 'borrow_request' || n.type === 'borrow_accepted' || n.type === 'borrow_declined') {
                    const liveReq = borrowReqMap.get(n.postId) || getCachedBorrowRequest(n.postId) || null;
                    const itemName = liveReq?.itemName || extractBorrowItemNameFromPreview(n.previewText || '');
                    const msg = formatBorrowNotificationCardMessage(n.type, actor, itemName, lang);
                    const thumbSrc = safeImgSrc(liveReq?.itemThumb || '');
                    const durTxt = formatBorrowDurationLabel(liveReq?.durationLabel || '', lang);
                    const noteTxt = String(liveReq?.note || '').trim();
                    const isIncoming = n.type === 'borrow_request';
                    const status = liveReq?.status || (n.type === 'borrow_accepted' ? BORROW_STATUS.ACCEPTED : (n.type === 'borrow_declined' ? BORROW_STATUS.DECLINED : BORROW_STATUS.PENDING));
                    const isBusy = busyBorrowIds.has(n.postId);
                    return `
                      <div class="card notif-borrow-card${!n.read ? ' is-unread' : ''}" data-notif-idx="${escHtml(n.notifId)}">
                        <div class="notif-borrow-top">
                          <span data-notif-actor-uid="${escHtml(n.fromUid)}" style="display:inline-flex; flex-shrink:0; cursor:pointer;" title="${localizedText(lang, 'Profili Gör', 'View Profile')}">${avatarCircleHtml(n.fromAvatar, actor, 36)}</span>
                          <div class="notif-borrow-copy">
                            <div class="notif-borrow-msg">${escHtml(msg)}</div>
                            ${isIncoming && (durTxt || noteTxt) ? `
                              <div class="notif-borrow-meta">
                                ${durTxt ? `<span class="notif-borrow-dur">${escHtml(durTxt)}</span>` : ''}
                                ${noteTxt ? `<span class="notif-borrow-note">“${escHtml(noteTxt)}”</span>` : ''}
                              </div>
                            ` : ''}
                            <div class="muted-note" style="font-size:11px;">${fmtSocialRel(n.createdAtMs)}</div>
                          </div>
                          ${thumbSrc ? `<img class="notif-borrow-thumb" src="${thumbSrc}" alt="${escHtml(itemName)}" />` : ''}
                          ${!n.read ? '<span class="notif-unread-dot"></span>' : ''}
                        </div>
                        <div class="notif-borrow-footer">
                          ${isIncoming && status === BORROW_STATUS.PENDING ? `
                            <button type="button" class="btn-primary btn-sm borrow-accent-btn" data-borrow-notif-act="accept" data-borrow-req-id="${escHtml(n.postId)}" data-borrow-notif-id="${escHtml(n.notifId)}" ${isBusy ? 'disabled' : ''}>${svgIcon('check', 14)} ${localizedText(lang, 'Onayla', 'Approve')}</button>
                            <button type="button" class="btn-secondary btn-sm" data-borrow-notif-act="decline" data-borrow-req-id="${escHtml(n.postId)}" data-borrow-notif-id="${escHtml(n.notifId)}" ${isBusy ? 'disabled' : ''}>${localizedText(lang, 'Reddet', 'Decline')}</button>
                          ` : borrowStatusPillHtml(status, isIncoming)}
                        </div>
                      </div>
                    `;
                  }
                  let msg = `${actor} ${n.previewText || ''}`;
                  if (n.type === 'follow_request') msg = `${actor} seni takip etmek istedi`;
                  else if (n.type === 'follow_accepted') msg = `${actor} takip isteğini kabul etti`;
                  else if (n.type === 'new_follower') msg = `${actor} seni takip etmeye başladı`;
                  else if (n.type === 'post_like' || n.type === 'comment_like') {
                    if (isCommentLikeNotification(n.type, n.previewText, n.notifId)) {
                      const snippet = localizeNotificationSnippet(stripCommentLikePrefix(n.previewText), lang);
                      msg = snippet
                        ? localizedText(lang, `${actor} yorumunu beğendi: ${snippet}`, `${actor} liked your comment: ${snippet}`)
                        : localizedText(lang, `${actor} yorumunu beğendi`, `${actor} liked your comment`);
                    } else {
                      msg = localizedText(lang, `${actor} gönderini beğendi`, `${actor} liked your post`);
                    }
                  }
                  else if (n.type === 'post_comment') {
                    if (isCommentReplyNotification(n.type, n.previewText)) {
                      const replyBody = stripCommentReplyPrefix(n.previewText);
                      msg = localizedText(lang, `${actor} yorumuna yanıt verdi: ${replyBody}`, `${actor} replied to your comment: ${replyBody}`);
                    } else {
                      msg = localizedText(lang, `${actor} gönderine yorum yaptı: ${n.previewText || ''}`, `${actor} commented on your post: ${n.previewText || ''}`);
                    }
                  }
                  else if (n.type === 'dm_request') msg = `${actor} sana mesaj isteği gönderdi`;
                  else if (n.type === 'dm_post_reply') msg = `${actor} gönderine özel yanıt verdi: ${n.previewText || ''}`;
                  else if (n.type === 'dm_message') msg = `${actor} mesaj gönderdi: ${n.previewText || ''}`;
                  return `
                    <div class="card" data-notif-idx="${escHtml(n.notifId)}" style="padding:10px; display:flex; align-items:center; gap:10px; cursor:pointer; ${!n.read ? 'border-color:var(--accent); background:var(--secondary);' : ''}">
                      <span data-notif-actor-uid="${escHtml(n.fromUid)}" style="display:inline-flex; flex-shrink:0; cursor:pointer;" title="${localizedText(lang, 'Profili Gör', 'View Profile')}">${avatarCircleHtml(n.fromAvatar, actor, 36)}</span>
                      <div style="flex:1; min-width:0;">
                        <div style="font-size:12.5px; line-height:1.4;">${escHtml(msg)}</div>
                        <div class="muted-note" style="font-size:11px;">${fmtSocialRel(n.createdAtMs)}</div>
                      </div>
                      ${!n.read ? '<span style="width:8px; height:8px; border-radius:50%; background:var(--accent); flex-shrink:0;"></span>' : ''}
                    </div>
                  `;
                }).join('')}
              </div>
            `}
          `;

          mount.querySelectorAll('[data-borrow-notif-act]').forEach((btn) => {
            btn.addEventListener('click', async (e) => {
              e.stopPropagation();
              const reqId = btn.dataset.borrowReqId || '';
              const notifId = btn.dataset.borrowNotifId || '';
              const accept = btn.dataset.borrowNotifAct === 'accept';
              if (!reqId || busyBorrowIds.has(reqId)) return;
              busyBorrowIds.add(reqId);
              renderNotifList(reqs, notifs);
              try {
                const targetNotif = notifs.find((x) => x.notifId === notifId);
                if (targetNotif) markNotificationRead(targetNotif).catch(() => {});
                const updated = await respondToBorrowRequest(reqId, accept, loadLocalProfile());
                borrowReqMap.set(reqId, updated);
                if (targetNotif) targetNotif.read = true;
                showToast(
                  accept
                    ? localizedText(lang, 'Ödünç isteği onaylandı!', 'Borrow request approved!')
                    : localizedText(lang, 'Ödünç isteği reddedildi.', 'Borrow request declined.')
                );
              } catch (err) {
                showToast(sanitizeErrorMessage(err));
              } finally {
                busyBorrowIds.delete(reqId);
                if (modalEl.isConnected) renderNotifList(reqs, notifs);
              }
            });
          });

          mount.querySelector('#actMarkReadBtn')?.addEventListener('click', async () => {
            try {
              await markAllNotificationsRead(notifs);
              await loadAndRender();
            } catch (err) {
              showToast(sanitizeErrorMessage(err));
            }
          });
          mount.querySelectorAll('[data-act-user]').forEach((el) => el.addEventListener('click', () => {
            close();
            onOpenPublicProfile?.(el.dataset.actUser, false);
          }));
          mount.querySelectorAll('[data-req-decline]').forEach((btn) => btn.addEventListener('click', async () => {
            btn.disabled = true;
            const myUid = getStoredUid();
            try {
              await unfollowOrCancel(btn.dataset.reqDecline, myUid);
              showToast(localizedText(lang, 'İstek reddedildi', 'Declined'));
              await loadAndRender();
            } catch (err) {
              btn.disabled = false;
              showToast(sanitizeErrorMessage(err));
            }
          }));
          mount.querySelectorAll('[data-req-accept]').forEach((btn) => btn.addEventListener('click', async () => {
            const ok = await requireUsernameOrPrompt(
              { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
              localizedText(lang, 'Takip isteğini onaylamak için önce kullanıcı adı oluşturmalısın.', 'Create a username before accepting follow requests.')
            );
            if (!ok) return;
            btn.disabled = true;
            const uid = btn.dataset.reqAccept;
            try {
              await acceptFollowRequest(uid);
              const bundle = await fetchProfileBundle(uid, false).catch(() => null);
              acceptedState.set(uid, { user: reqs.find((x) => x.uid === uid), followedBack: Boolean(bundle?.followStatus) });
              showToast(localizedText(lang, 'Takip isteği kabul edildi', 'Follow request accepted'));
              await loadAndRender();
            } catch (err) {
              btn.disabled = false;
              showToast(sanitizeErrorMessage(err));
            }
          }));
          mount.querySelectorAll('[data-req-followback]').forEach((btn) => btn.addEventListener('click', async () => {
            const uid = btn.dataset.reqFollowback;
            const info = acceptedState.get(uid);
            if (!info?.user) return;
            const ok = await requireUsernameOrPrompt(
              { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
              localizedText(lang, 'Geri takip etmek için önce kullanıcı adı oluşturmalısın.', 'Create a username before following back.')
            );
            if (!ok) return;
            btn.disabled = true;
            try {
              await followUser(info.user);
              acceptedState.set(uid, { ...info, followedBack: true });
              showToast(localizedText(lang, 'Geri takip edildi!', 'Followed back!'));
              await loadAndRender();
            } catch (err) {
              btn.disabled = false;
              showToast(sanitizeErrorMessage(err));
            }
          }));
          mount.querySelectorAll('[data-notif-actor-uid]').forEach((av) => av.addEventListener('click', (e) => {
            e.stopPropagation();
            const uid = av.dataset.notifActorUid;
            if (!uid) return;
            const card = av.closest('[data-notif-idx]');
            const notif = card ? notifs.find((x) => x.notifId === card.dataset.notifIdx) : null;
            if (notif) markNotificationRead(notif).catch(() => {});
            close();
            onOpenPublicProfile?.(uid, false);
          }));
          mount.querySelectorAll('[data-notif-idx]').forEach((card) => card.addEventListener('click', () => {
            const notif = notifs.find((x) => x.notifId === card.dataset.notifIdx);
            if (!notif) return;
            markNotificationRead(notif).catch(() => {});
            close();
            const route = resolveNotificationRoute(notif);
            if (route.kind === 'dm') {
              if (onOpenDmUid) onOpenDmUid(route.uid);
              else onOpenPublicProfile?.(route.uid, false);
            } else if (route.kind === 'post' && onOpenPost) {
              onOpenPost(route.postId, route.postOwnerUid);
            } else if (route.kind === 'profile') {
              onOpenPublicProfile?.(route.uid, false);
            } else if (notif.fromUid) {
              onOpenPublicProfile?.(notif.fromUid, false);
            }
          }));
      };

      let lastReqs = [];
      let lastNotifs = [];
      const onBorrowSync = (ev) => {
        if (!modalEl.isConnected) {
          window.removeEventListener('dolabim-borrow-updated', onBorrowSync);
          return;
        }
        const req = ev?.detail?.request;
        if (req?.reqId) {
          borrowReqMap.set(req.reqId, req);
          renderNotifList(lastReqs, lastNotifs);
        }
      };
      window.addEventListener('dolabim-borrow-updated', onBorrowSync);

      const loadAndRender = async () => {
        try {
          const [reqs, rawNotifs] = await Promise.all([
            fetchPendingFollowRequests().catch(() => []),
            fetchMyNotifications().catch(() => [])
          ]);
          const notifs = rawNotifs.filter((n) => n.type !== 'dm_message' && n.type !== 'dm_request' && n.type !== 'dm_post_reply');
          const borrowIds = notifs
            .filter((n) => (n.type === 'borrow_request' || n.type === 'borrow_accepted' || n.type === 'borrow_declined') && n.postId)
            .map((n) => n.postId);
          if (borrowIds.length) {
            const fetched = await fetchBorrowRequestsByIds(borrowIds).catch(() => new Map());
            fetched.forEach((val, key) => borrowReqMap.set(key, val));
          }
          lastReqs = reqs;
          lastNotifs = notifs;
          renderNotifList(reqs, notifs);
        } catch (err) {
          mount.innerHTML = `<div class="card muted-note">${escHtml(sanitizeErrorMessage(err))}</div>`;
        }
      };

      await loadAndRender();
    }
  });
}

// ==========================================
// 2) PER-PHOTO EDITOR (ROTATE + ASPECT CROP + 6 FILTERS)
// ==========================================
export function openPostPhotoEditorModal({ sourceDataUrl, openModal, lang = 'TR', S, onSave }) {
  let rotDeg = 0;
  let aspectMode = 'orig';
  let filterId = 'original';

  openModal({
    title: localizedText(lang, 'Fotoğraf Düzenleyici', 'Photo Editor'),
    fullscreen: true,
    bodyHtml: `
      <div style="display:flex; flex-direction:column; gap:12px;">
        <canvas id="peCanvas" class="photo-editor-canvas" width="600" height="600"></canvas>
        <div class="chip-row flush">
          <button type="button" class="chip-pill" id="peRotateBtn">${svgIcon('rotateRight', 15)} 90°</button>
          <button type="button" class="chip-pill selected" data-pe-aspect="orig">${localizedText(lang, 'Orijinal', 'Original')}</button>
          <button type="button" class="chip-pill" data-pe-aspect="1:1">1:1</button>
          <button type="button" class="chip-pill" data-pe-aspect="4:5">4:5</button>
          <button type="button" class="chip-pill" data-pe-aspect="16:9">16:9</button>
        </div>
        <div class="chip-row flush">
          ${PHOTO_EDITOR_FILTERS.map((f) => `
            <button type="button" class="chip-pill ${f.id === 'original' ? 'selected' : ''}" data-pe-filter="${escHtml(f.id)}">${escHtml(localizedText(lang, f.tr, f.en))}</button>
          `).join('')}
        </div>
      </div>
    `,
    footerHtml: `
      <div class="btn-row" style="width:100%;">
        <button type="button" class="btn-secondary" id="peCancelBtn" style="flex:1;">${escHtml(S().close)}</button>
        <button type="button" class="btn-primary" id="peApplyBtn" style="flex:1;">${localizedText(lang, 'Uygula', 'Apply')}</button>
      </div>
    `,
    onMount: (close, modalEl) => {
      const canvas = modalEl.querySelector('#peCanvas');
      const ctx2d = canvas.getContext('2d');
      const srcImg = new Image();

      const drawPreview = () => {
        if (!srcImg.complete || !srcImg.naturalWidth) return;
        const iw = srcImg.naturalWidth;
        const ih = srcImg.naturalHeight;
        const swap = rotDeg % 180 !== 0;
        const rw = swap ? ih : iw;
        const rh = swap ? iw : ih;

        let cropW = rw;
        let cropH = rh;
        const targetRatio = aspectMode === '1:1' ? 1 : aspectMode === '4:5' ? 0.8 : aspectMode === '16:9' ? 16 / 9 : 0;
        if (targetRatio > 0) {
          if (rw / rh > targetRatio) {
            cropW = Math.max(1, Math.round(rh * targetRatio));
          } else {
            cropH = Math.max(1, Math.round(rw / targetRatio));
          }
        }
        const maxSide = 1440;
        const scale = Math.min(1, maxSide / Math.max(cropW, cropH));
        canvas.width = Math.max(64, Math.round(cropW * scale));
        canvas.height = Math.max(64, Math.round(cropH * scale));

        const filterMeta = PHOTO_EDITOR_FILTERS.find((f) => f.id === filterId) || PHOTO_EDITOR_FILTERS[0];
        ctx2d.save();
        ctx2d.clearRect(0, 0, canvas.width, canvas.height);
        ctx2d.filter = filterMeta.css;
        ctx2d.translate(canvas.width / 2, canvas.height / 2);
        ctx2d.rotate((rotDeg * Math.PI) / 180);
        const drawW = iw * scale;
        const drawH = ih * scale;
        ctx2d.drawImage(srcImg, -drawW / 2, -drawH / 2, drawW, drawH);
        ctx2d.restore();
      };

      srcImg.onload = drawPreview;
      srcImg.src = sourceDataUrl;

      modalEl.querySelector('#peRotateBtn')?.addEventListener('click', () => {
        rotDeg = (rotDeg + 90) % 360;
        drawPreview();
      });
      modalEl.querySelectorAll('[data-pe-aspect]').forEach((b) => b.addEventListener('click', () => {
        aspectMode = b.dataset.peAspect;
        modalEl.querySelectorAll('[data-pe-aspect]').forEach((x) => x.classList.toggle('selected', x === b));
        drawPreview();
      }));
      modalEl.querySelectorAll('[data-pe-filter]').forEach((b) => b.addEventListener('click', () => {
        filterId = b.dataset.peFilter;
        modalEl.querySelectorAll('[data-pe-filter]').forEach((x) => x.classList.toggle('selected', x === b));
        drawPreview();
      }));
      modalEl.querySelector('#peCancelBtn')?.addEventListener('click', close);
      modalEl.querySelector('#peApplyBtn')?.addEventListener('click', () => {
        if (!srcImg.complete || !srcImg.naturalWidth) return;
        const edited = canvas.toDataURL('image/jpeg', 0.90);
        close();
        onSave(edited);
      });
    }
  });
}

// ==========================================
// 3) CREATE POST MODAL (CAMERA / GALLERY / VIDEO / EDITOR)
// ==========================================
export function openCreatePostModal({
  items,
  openModal,
  showToast,
  lang = 'TR',
  S,
  pickFilesFromInput,
  onCreated
}) {
  let postKind = 'outfit';
  let caption = '';
  let photoDataUrls = [];
  let selectedVideoFile = null;
  let attachedItem = null;
  let busy = false;
  const profile = loadLocalProfile();

  openModal({
    title: localizedText(lang, 'Yeni Gönderi Oluştur', 'Create Post'),
    fullscreen: true,
    bodyHtml: `
      <div id="cpBody" style="display:flex; flex-direction:column; gap:12px;">
        <div class="chip-row flush" id="cpKindRow">
          ${SOCIAL_POST_KINDS.map((k) => `
            <button type="button" class="chip-pill ${k.key === postKind ? 'selected' : ''}" data-cp-kind="${escHtml(k.key)}">${escHtml(localizedText(lang, k.tr, k.en))}</button>
          `).join('')}
        </div>
        <textarea id="cpCaption" class="input-field" rows="3" maxlength="800" placeholder="${localizedText(lang, 'Kombinin veya parçan hakkında yaz...', 'Write about your outfit or piece...')}"></textarea>
        <div class="btn-row">
          <button type="button" class="btn-secondary btn-sm" id="cpCamPhotoBtn" style="flex:1;">${svgIcon('camera', 16)} ${localizedText(lang, 'Foto Çek', 'Camera')}</button>
          <button type="button" class="btn-secondary btn-sm" id="cpGalPhotoBtn" style="flex:1;">${svgIcon('photoLibrary', 16)} ${localizedText(lang, 'Galeri', 'Gallery')}</button>
        </div>
        <div class="btn-row">
          <button type="button" class="btn-secondary btn-sm" id="cpRecVidBtn" style="flex:1;">${svgIcon('videocam', 16)} ${localizedText(lang, 'Video Çek', 'Record Video')}</button>
          <button type="button" class="btn-secondary btn-sm" id="cpPickVidBtn" style="flex:1;">${svgIcon('videoLibrary', 16)} ${localizedText(lang, 'Video Yükle', 'Upload Video')}</button>
        </div>
        <div id="cpMediaPreview" style="display:flex; gap:10px; overflow-x:auto;"></div>
        <div style="display:flex; align-items:center; gap:8px;">
          <select id="cpItemSelect" class="input-field" style="flex:1;">
            <option value="">${localizedText(lang, 'Dolabımdan kıyafet ekle (opsiyonel)...', 'Attach wardrobe piece (optional)...')}</option>
            ${(items || []).slice(0, 60).map((it) => `<option value="${escHtml(it.id)}">${escHtml(it.name || it.subCategory)}</option>`).join('')}
          </select>
        </div>
        <div class="card muted-note" style="font-size:11.5px; padding:10px;">
          ${profile.isPrivate
            ? localizedText(lang, 'Hesabın gizli: Bu gönderi yalnızca onaylı takipçilerine görünür.', 'Private account: Visible to accepted followers only.')
            : localizedText(lang, 'Hesabın herkese açık: Tüm kullanıcılar gönderini görebilir.', 'Public account: Visible to everyone.')}
        </div>
      </div>
    `,
    footerHtml: `
      <div class="btn-row" style="width:100%;">
        <button type="button" class="btn-secondary" id="cpCancelBtn" style="flex:1;">${escHtml(S().close)}</button>
        <button type="button" class="btn-primary" id="cpPublishBtn" style="flex:1.4;">${localizedText(lang, 'Paylaş', 'Publish')}</button>
      </div>
    `,
    onMount: (close, modalEl) => {
      const renderPreviews = () => {
        const box = modalEl.querySelector('#cpMediaPreview');
        if (selectedVideoFile) {
          box.innerHTML = `
            <div class="card" style="width:100%; padding:10px; display:flex; align-items:center; justify-content:space-between;">
              <strong style="font-size:12px;">Video hazır (${Math.round(selectedVideoFile.size / 1024)} KB)</strong>
              <button type="button" class="btn-secondary btn-sm" id="cpClearVidBtn">${svgIcon('close', 14)}</button>
            </div>
          `;
          box.querySelector('#cpClearVidBtn')?.addEventListener('click', () => {
            selectedVideoFile = null;
            renderPreviews();
          });
          return;
        }
        box.innerHTML = photoDataUrls.map((url, idx) => `
          <div class="card" style="min-width:128px; width:128px; padding:6px; display:flex; flex-direction:column; gap:6px;">
            <img src="${escHtml(safeImgSrc(url))}" style="width:100%; height:112px; object-fit:cover; border-radius:8px;" />
            <div style="display:flex; justify-content:space-between; font-size:11px;">
              <button type="button" class="link-btn" data-cp-edit="${idx}" style="color:var(--accent); font-weight:700;">${localizedText(lang, 'Düzenle', 'Edit')}</button>
              <button type="button" class="link-btn" data-cp-del="${idx}" style="color:var(--danger);">${localizedText(lang, 'Kaldır', 'Remove')}</button>
            </div>
          </div>
        `).join('');
        box.querySelectorAll('[data-cp-edit]').forEach((b) => b.addEventListener('click', () => {
          const idx = Number(b.dataset.cpEdit);
          openPostPhotoEditorModal({
            sourceDataUrl: photoDataUrls[idx],
            openModal,
            lang,
            S,
            onSave: (edited) => {
              photoDataUrls[idx] = edited;
              renderPreviews();
            }
          });
        }));
        box.querySelectorAll('[data-cp-del]').forEach((b) => b.addEventListener('click', () => {
          const idx = Number(b.dataset.cpDel);
          photoDataUrls = photoDataUrls.filter((_, i) => i !== idx);
          renderPreviews();
        }));
      };

      modalEl.querySelectorAll('[data-cp-kind]').forEach((b) => b.addEventListener('click', () => {
        postKind = b.dataset.cpKind;
        modalEl.querySelectorAll('[data-cp-kind]').forEach((x) => x.classList.toggle('selected', x === b));
      }));
      modalEl.querySelector('#cpItemSelect')?.addEventListener('change', (e) => {
        attachedItem = (items || []).find((it) => it.id === e.target.value) || null;
      });
      modalEl.querySelector('#cpCamPhotoBtn')?.addEventListener('click', async () => {
        const files = await pickFilesFromInput('socialPostCamInput');
        if (!files[0]) return;
        try {
          await validateSocialImageFile(files[0], { allowGif: false, lang });
          const oriented = await fileToOrientedDataUrl(files[0], 1440);
          const dataUrl = await compressDataUrlForCloud(oriented, 205000, 1440);
          if (dataUrl) { selectedVideoFile = null; photoDataUrls = [...photoDataUrls, dataUrl].slice(0, 4); renderPreviews(); }
        } catch (err) {
          showToast(sanitizeErrorMessage(err, localizedText(lang, 'Fotoğraf açılamadı', 'Could not open image')));
        }
      });
      modalEl.querySelector('#cpGalPhotoBtn')?.addEventListener('click', async () => {
        const files = await pickFilesFromInput('socialPostGalInput');
        let failedCount = 0;
        for (const f of files.slice(0, 4)) {
          try {
            await validateSocialImageFile(f, { allowGif: false, lang });
            const oriented = await fileToOrientedDataUrl(f, 1440);
            const dataUrl = await compressDataUrlForCloud(oriented, 205000, 1440);
            if (dataUrl) photoDataUrls.push(dataUrl);
          } catch {
            failedCount += 1;
          }
        }
        photoDataUrls = photoDataUrls.slice(0, 4);
        selectedVideoFile = null;
        renderPreviews();
        if (failedCount > 0) showToast(localizedText(lang, 'Bazı görseller açılamadı', 'Some images could not be opened'));
      });
      const handleVidPick = async (inputId) => {
        const files = await pickFilesFromInput(inputId);
        const vf = files[0];
        if (!vf) return;
        if (vf.size > 7500000) {
          showToast(localizedText(lang, 'Video boyutu en fazla 7.5 MB olabilir', 'Video max size is 7.5 MB'));
          return;
        }
        try {
          await validateUploadedVideoFile(vf);
        } catch {
          showToast(localizedText(lang, 'Geçersiz veya desteklenmeyen video dosyası', 'Invalid or unsupported video file'));
          return;
        }
        photoDataUrls = [];
        selectedVideoFile = vf;
        postKind = 'video';
        modalEl.querySelectorAll('[data-cp-kind]').forEach((x) => x.classList.toggle('selected', x.dataset.cpKind === 'video'));
        renderPreviews();
      };
      modalEl.querySelector('#cpRecVidBtn')?.addEventListener('click', () => handleVidPick('socialPostVidCamInput'));
      modalEl.querySelector('#cpPickVidBtn')?.addEventListener('click', () => handleVidPick('socialPostVidGalInput'));
      modalEl.querySelector('#cpCancelBtn')?.addEventListener('click', close);
      modalEl.querySelector('#cpPublishBtn')?.addEventListener('click', async () => {
        if (busy) return;
        const acceptedCg = await ensureCommunityGuidelinesConsent({ openModal, showToast, lang });
        if (!acceptedCg) return;
        caption = modalEl.querySelector('#cpCaption')?.value || '';
        const mediaType = selectedVideoFile ? 'video' : (photoDataUrls.length ? 'photo' : 'text');
        if (mediaType === 'text' && !caption.trim()) {
          showToast(localizedText(lang, 'Yazı, fotoğraf veya video eklemelisin', 'Add text, photo or video'));
          return;
        }
        busy = true;
        const pubBtn = modalEl.querySelector('#cpPublishBtn');
        if (pubBtn) { pubBtn.disabled = true; pubBtn.textContent = localizedText(lang, 'Paylaşılıyor...', 'Publishing...'); }
        try {
          const created = await createSocialPost({
            profile: loadLocalProfile(),
            postKind,
            caption,
            mediaType,
            photoDataUrls,
            videoFile: selectedVideoFile,
            attachedItem,
            lang,
            onStatus: (msg) => {
              if (pubBtn) pubBtn.textContent = msg;
            }
          });
          feedPostsCache = [created, ...feedPostsCache];
          feedCommentsCountCache.set(created.postId, 0);
          close();
          showToast(localizedText(lang, 'Gönderi paylaşıldı!', 'Post published!'));
          onCreated?.(created);
        } catch (err) {
          showToast(sanitizeErrorMessage(err));
          busy = false;
          if (pubBtn) { pubBtn.disabled = false; pubBtn.textContent = localizedText(lang, 'Paylaş', 'Publish'); }
        }
      });
    }
  });
}

// ==========================================
// 4) COMMENTS + CAMERA/GALLERY + ANIMATED GIF MODAL
// ==========================================
export function openPostCommentsModal({
  post,
  openModal,
  showToast,
  lang = 'TR',
  S,
  appState = {},
  photoMap = new Map(),
  onProfileUpdated,
  pickFilesFromInput,
  onOpenPublicProfile,
  onRefreshPosts
}) {
  let mediaType = 'none';
  let mediaBase64 = '';
  let mediaUrl = '';
  let showGifs = false;
  let sending = false;
  let activePhotoIdx = 0;
  const presets = getGifPresets(lang);
  const postPhotos = post.mediaType === 'photo' && Array.isArray(post.photos) ? post.photos.filter(Boolean) : [];
  const coverSrc = postPhotos[0] || (post.mediaType === 'video' ? post.posterBase64 : '') || '';
  const authorLabel = post.ownerUsername ? `@${post.ownerUsername}` : (post.ownerDisplayName || localizedText(lang, 'Kullanıcı', 'User'));
  const authorDisplay = post.ownerDisplayName || authorLabel;
  const likeState = feedLikesCache.get(post.postId) || { count: Number(post.likeCount) || 0, liked: false };
  let currentCommentCount = getResolvedCommentCount(post);

  let cleanupKeyboardAvoidance = null;

  openModal({
    title: '',
    hideCloseX: true,
    fullscreen: false,
    panelClass: 'comments-split-modal',
    onClose: () => {
      cleanupKeyboardAvoidance?.();
      cleanupKeyboardAvoidance = null;
    },
    bodyHtml: `
      <div class="comments-split-shell" id="cmSplitShell">
        <section class="comments-post-pane" aria-label="${localizedText(lang, 'Gönderi Önizlemesi', 'Post Preview')}">
          <div class="comments-post-card">
            <div class="comments-post-header">
              <div class="comments-post-author" id="cmPostAuthorBtn">
                ${avatarCircleHtml(post.ownerAvatar, authorDisplay, 32)}
                <div class="comments-post-author-meta">
                  <span class="comments-post-author-name">${escHtml(authorDisplay)}</span>
                  <span class="comments-post-author-sub">${post.ownerUsername ? `@${escHtml(post.ownerUsername)} · ` : ''}${escHtml(fmtSocialRel(post.createdAtMs))}</span>
                </div>
              </div>
              <div class="comments-post-actions">
                <button type="button" class="social-action-btn ${likeState.liked ? 'liked' : ''}" id="cmPostLikeBtn" aria-pressed="${Boolean(likeState.liked)}">
                  ${svgIcon(likeState.liked ? 'favoriteFilled' : 'favoriteBorder', 18)} <span id="cmPostLikeCount">${likeState.count || 0}</span>
                </button>
                <span class="social-action-btn comments-preview-count" id="cmPostCommentStat" aria-label="${localizedText(lang, 'Yorumlar', 'Comments')}, ${currentCommentCount}">
                  ${svgIcon('chatBubble', 17)} <span id="cmPostCommentCount">${currentCommentCount}</span>
                </span>
              </div>
            </div>
            ${coverSrc ? `
              <div class="comments-post-media-wrap" id="cmPostMediaWrap">
                <img class="comments-post-media-img" id="cmPostMediaImg" src="${escHtml(safeImgSrc(coverSrc))}" alt="${escHtml(post.caption || authorDisplay)}" />
                ${postPhotos.length > 1 ? `
                  <span class="comments-post-media-counter" id="cmPostMediaCounter">1/${postPhotos.length}</span>
                  <button type="button" class="comments-post-media-nav prev" id="cmPostPrevImg" aria-label="${localizedText(lang, 'Önceki', 'Previous')}">${svgIcon('chevronLeft', 18)}</button>
                  <button type="button" class="comments-post-media-nav next" id="cmPostNextImg" aria-label="${localizedText(lang, 'Sonraki', 'Next')}">${svgIcon('chevronRight', 18)}</button>
                ` : ''}
                ${post.mediaType === 'video' ? `<span class="comments-post-media-counter">${localizedText(lang, 'Video', 'Video')}</span>` : ''}
              </div>
            ` : ''}
            ${post.caption ? `<div class="comments-post-caption">${escHtml(post.caption)}</div>` : ''}
          </div>
          <div class="comments-post-compact-bar" id="cmPostCompactBar">
            ${coverSrc ? `<img class="comments-compact-thumb" id="cmCompactThumb" src="${escHtml(safeImgSrc(coverSrc))}" alt="" />` : avatarCircleHtml(post.ownerAvatar, authorDisplay, 36)}
            <div class="comments-compact-meta" id="cmCompactAuthorBtn" style="cursor:pointer;">
              <span class="comments-compact-author">${escHtml(authorLabel)}</span>
              <span class="comments-compact-caption">${escHtml(post.caption || localizedText(lang, 'Gönderiye yorum yapıyorsun', 'Commenting on this post'))}</span>
            </div>
          </div>
        </section>

        <section class="comments-sheet-pane" id="cmSheetPane" aria-label="${localizedText(lang, 'Yorumlar', 'Comments')}">
          <div class="comments-sheet-drag-zone" id="cmDragZone">
            <div class="comments-sheet-handle" aria-hidden="true"><span></span></div>
            <div class="comments-sheet-header">
              <h3 class="comments-sheet-title" id="cmHeaderTitle">${localizedText(lang, 'Yorumlar', 'Comments')}</h3>
              <button type="button" class="btn-icon-ghost" id="cmCloseBtn" aria-label="${localizedText(lang, 'Kapat', 'Close')}">${svgIcon('close', 20)}</button>
            </div>
          </div>

          <div class="comments-sort-bar" id="cmSortBar" role="tablist" aria-label="${localizedText(lang, 'Yorum sıralama', 'Comment sort')}">
            ${COMMENT_SORT_MODES.map((m) => `
              <button type="button" role="tab" class="comments-sort-pill${m.key === 'newest' ? ' selected' : ''}" data-cm-sort="${escHtml(m.key)}" aria-selected="${m.key === 'newest' ? 'true' : 'false'}">
                <span class="comments-sort-ico" aria-hidden="true">${svgIcon(m.icon, 14)}</span>
                <span>${escHtml(localizedText(lang, m.tr, m.en))}</span>
              </button>
            `).join('')}
          </div>

          <div class="comments-scroll-list" id="cmList">
            <div class="card muted-note" style="text-align:center; padding:20px;">${localizedText(lang, 'Yorumlar yükleniyor...', 'Loading comments...')}</div>
          </div>

          <div class="comments-extras-zone">
            <div id="cmGifDrawer" style="display:none; flex-direction:column; gap:8px; margin-bottom:6px;" class="card">
              <div style="display:flex; gap:6px;">
                <input id="cmExtGifUrl" class="input-field" placeholder="Tenor / Giphy HTTPS GIF URL..." style="flex:1; padding:8px 10px; font-size:12px;" />
                <button type="button" class="btn-secondary btn-sm" id="cmAddExtGifBtn">${localizedText(lang, 'Ekle', 'Add')}</button>
              </div>
              <div class="gif-grid">
                ${presets.map((g) => `
                  <button type="button" class="gif-tile" data-gif-id="${escHtml(g.id)}">
                    <img src="${escHtml(g.dataUrl)}" alt="${escHtml(g.label)}" />
                    <span style="font-size:10px; color:var(--ink-muted);">${escHtml(g.label)}</span>
                  </button>
                `).join('')}
              </div>
            </div>
            <div id="cmDraftMedia" style="display:none; align-items:center; gap:8px; margin-bottom:6px;" class="card"></div>
            <div id="cmReplyBar" class="comments-reply-bar" style="display:none;"></div>
          </div>

          <div class="comments-composer-bar">
            <button type="button" class="btn-icon-ghost" id="cmCamBtn" title="${localizedText(lang, 'Kamera', 'Camera')}">${svgIcon('camera', 20)}</button>
            <button type="button" class="btn-icon-ghost" id="cmGalBtn" title="${localizedText(lang, 'Galeri / GIF', 'Gallery / GIF')}">${svgIcon('photoLibrary', 20)}</button>
            <button type="button" class="btn-icon-ghost" id="cmGifBtn" title="GIF" style="color:var(--accent);">${svgIcon('gif', 22)}</button>
            <textarea id="cmTextInput" class="input-field comments-text-input" rows="1" maxlength="500" placeholder="${localizedText(lang, 'Yorum yaz...', 'Add a comment...')}"></textarea>
            <button type="button" class="comments-send-btn" id="cmSendBtn" aria-label="${localizedText(lang, 'Gönder', 'Send')}">${svgIcon('send', 17)}</button>
          </div>
        </section>
      </div>
    `,
    onMount: async (close, modalEl) => {
      const myUid = getStoredUid();
      const panelEl = modalEl.querySelector('.comments-split-modal');
      const sheetPane = modalEl.querySelector('#cmSheetPane');
      const dragZone = modalEl.querySelector('#cmDragZone');
      const listEl = modalEl.querySelector('#cmList');
      const titleEl = modalEl.querySelector('#cmHeaderTitle');
      const gifDrawer = modalEl.querySelector('#cmGifDrawer');
      const draftBox = modalEl.querySelector('#cmDraftMedia');
      const replyBarEl = modalEl.querySelector('#cmReplyBar');
      const textInputEl = modalEl.querySelector('#cmTextInput');
      const extGifInputEl = modalEl.querySelector('#cmExtGifUrl');

      modalEl.classList.add('comments-modal-backdrop');
      modalEl.querySelector('#cmCloseBtn')?.addEventListener('click', close);

      const openProfile = (uid) => {
        if (!uid) return;
        close();
        onOpenPublicProfile?.(uid, false);
      };
      modalEl.querySelector('#cmPostAuthorBtn')?.addEventListener('click', () => openProfile(post.ownerUid));
      modalEl.querySelector('#cmCompactAuthorBtn')?.addEventListener('click', () => openProfile(post.ownerUid));

      const openPostPhotoZoom = () => {
        const list = postPhotos.length ? postPhotos : (coverSrc ? [coverSrc] : []);
        if (!list.length) return;
        openZoomablePhotoLightbox({
          photos: list,
          initialIndex: activePhotoIdx,
          title: authorDisplay,
          lang
        });
      };

      const updatePostPhoto = (delta) => {
        if (postPhotos.length <= 1) return;
        activePhotoIdx = (activePhotoIdx + delta + postPhotos.length) % postPhotos.length;
        const img = modalEl.querySelector('#cmPostMediaImg');
        const cnt = modalEl.querySelector('#cmPostMediaCounter');
        if (img) img.src = safeImgSrc(postPhotos[activePhotoIdx]);
        if (cnt) cnt.textContent = `${activePhotoIdx + 1}/${postPhotos.length}`;
      };

      modalEl.querySelector('#cmPostPrevImg')?.addEventListener('click', (e) => { e.stopPropagation(); updatePostPhoto(-1); });
      modalEl.querySelector('#cmPostNextImg')?.addEventListener('click', (e) => { e.stopPropagation(); updatePostPhoto(1); });
      modalEl.querySelector('#cmPostMediaWrap')?.addEventListener('click', openPostPhotoZoom);
      modalEl.querySelector('#cmCompactThumb')?.addEventListener('click', openPostPhotoZoom);

      // Post like toggle inside split/preview modal
      let togglingLike = false;
      modalEl.querySelector('#cmPostLikeBtn')?.addEventListener('click', async () => {
        if (togglingLike) return;
        togglingLike = true;
        try {
          const ok = await requireUsernameOrPrompt(
            { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
            localizedText(lang, 'Gönderi beğenmek için önce kullanıcı adı oluşturmalısın.', 'Create a username before liking posts.')
          );
          if (!ok) return;
          const likedNow = await togglePostLike(post, loadLocalProfile());
          const prev = feedLikesCache.get(post.postId) || { count: Number(post.likeCount) || 0, liked: false };
          const nextCount = Math.max(0, prev.count + (likedNow === prev.liked ? 0 : likedNow ? 1 : -1));
          feedLikesCache.set(post.postId, { liked: likedNow, count: nextCount });
          const btn = modalEl.querySelector('#cmPostLikeBtn');
          if (btn) {
            btn.classList.toggle('liked', likedNow);
            btn.setAttribute('aria-pressed', String(likedNow));
            btn.innerHTML = `${svgIcon(likedNow ? 'favoriteFilled' : 'favoriteBorder', 18)} <span id="cmPostLikeCount">${nextCount}</span>`;
          }
          onRefreshPosts?.();
        } catch (err) {
          showToast(sanitizeErrorMessage(err));
        } finally {
          togglingLike = false;
        }
      });

      // Drag handle downward swipe to dismiss on mobile
      if (dragZone && sheetPane) {
        let dragStartY = 0;
        let dragDy = 0;
        let draggingSheet = false;
        dragZone.addEventListener('pointerdown', (e) => {
          if (e.target.closest('button')) return;
          if (window.innerWidth > 768) return;
          draggingSheet = true;
          dragStartY = e.clientY;
          dragDy = 0;
          sheetPane.style.transition = 'none';
          dragZone.setPointerCapture(e.pointerId);
        });
        dragZone.addEventListener('pointermove', (e) => {
          if (!draggingSheet) return;
          dragDy = Math.max(0, e.clientY - dragStartY);
          sheetPane.style.transform = `translateY(${dragDy}px)`;
        });
        const finishSheetDrag = () => {
          if (!draggingSheet) return;
          draggingSheet = false;
          sheetPane.style.transition = 'transform 0.18s ease';
          if (dragDy > 72) {
            close();
          } else {
            sheetPane.style.transform = '';
          }
          dragDy = 0;
        };
        dragZone.addEventListener('pointerup', finishSheetDrag);
        dragZone.addEventListener('pointercancel', finishSheetDrag);
      }

      // Dynamic visualViewport-based keyboard avoidance on mobile (1:1 Android IME parity)
      const savedScrollY = window.scrollY || window.pageYOffset || 0;
      const pendingTimers = new Set();
      let pendingRaf = 0;
      let baselineViewportHeight = Math.max(window.innerHeight || 0, window.visualViewport?.height || 0);
      let lastViewportWidth = window.innerWidth || 0;
      let replyTarget = null;
      const expandedThreads = new Map();
      let highlightedCommentId = '';
      let sortMode = 'newest';
      let commentPin = null;
      let pinClockMs = Date.now();
      let freshTopCommentIds = [];
      let pinningBusy = false;
      const isPostOwner = Boolean(myUid && post.ownerUid === myUid);
      let pinTickerId = 0;

      const scheduleTimer = (fn, delayMs) => {
        const id = window.setTimeout(() => {
          pendingTimers.delete(id);
          fn();
        }, delayMs);
        pendingTimers.add(id);
      };

      const autoResizeCommentInput = () => {
        if (!textInputEl) return;
        textInputEl.style.height = 'auto';
        const nextH = Math.min(112, Math.max(40, textInputEl.scrollHeight || 40));
        textInputEl.style.height = `${nextH}px`;
      };

      const updateComposerPlaceholder = () => {
        if (!textInputEl) return;
        if (replyTarget) {
          textInputEl.placeholder = replyTarget.handle
            ? localizedText(lang, `${replyTarget.handle} kullanıcısına yanıt yaz...`, `Reply to ${replyTarget.handle}...`)
            : localizedText(lang, 'Yanıt yaz...', 'Write a reply...');
        } else {
          textInputEl.placeholder = localizedText(lang, 'Yorum yaz...', 'Add a comment...');
        }
      };

      const updateReplyBar = () => {
        updateComposerPlaceholder();
        if (!replyBarEl) return;
        if (!replyTarget) {
          replyBarEl.style.display = 'none';
          replyBarEl.innerHTML = '';
          return;
        }
        const headingText = replyTarget.handle
          ? localizedText(lang, `${replyTarget.handle} yorumuna yanıt veriyorsun`, `Replying to ${replyTarget.handle}`)
          : localizedText(lang, 'Yoruma yanıt veriyorsun', 'Replying to comment');
        replyBarEl.style.display = 'flex';
        replyBarEl.innerHTML = `
          <span class="comments-reply-stripe" aria-hidden="true"></span>
          <span class="comments-reply-icon" aria-hidden="true">${svgIcon('reply', 15)}</span>
          <div class="comments-reply-copy">
            <span class="comments-reply-label">${escHtml(headingText)}</span>
            ${replyTarget.previewText ? `<span class="comments-reply-preview">${escHtml(replyTarget.previewText)}</span>` : ''}
          </div>
          <button type="button" class="btn-icon-ghost comments-reply-clear" id="cmClearReplyBtn" aria-label="${localizedText(lang, 'Yanıtı iptal et', 'Cancel reply')}">${svgIcon('close', 15)}</button>
        `;
        replyBarEl.querySelector('#cmClearReplyBtn')?.addEventListener('click', () => {
          replyTarget = null;
          updateReplyBar();
        });
      };

      const clearCommentsViewportStyles = () => {
        modalEl.classList.remove('is-kb-open');
        panelEl?.classList.remove('is-kb-open');
        modalEl.style.removeProperty('--cm-vv-height');
        modalEl.style.removeProperty('--cm-vv-top');
        modalEl.style.removeProperty('--cm-kb-height');
      };

      const applyBackgroundScrollLock = (locked) => {
        document.documentElement.classList.toggle('comments-scroll-lock', locked);
        document.body.classList.toggle('comments-scroll-lock', locked);
      };
      applyBackgroundScrollLock(window.innerWidth <= 768);

      let wasKbOpen = false;
      const syncKeyboardAvoidance = () => {
        if (!modalEl.isConnected || !panelEl) return;
        const vw = window.innerWidth || document.documentElement.clientWidth || 0;
        const isMobile = vw <= 768;
        applyBackgroundScrollLock(isMobile);
        if (!isMobile) {
          if (wasKbOpen || modalEl.classList.contains('is-kb-open')) {
            clearCommentsViewportStyles();
            wasKbOpen = false;
          }
          return;
        }
        const vv = window.visualViewport;
        const innerH = window.innerHeight || document.documentElement.clientHeight || 0;
        const vvH = vv ? Math.max(180, Math.round(vv.height)) : innerH;
        const vvTop = vv ? Math.max(0, Math.round(vv.offsetTop)) : 0;
        const kbFromVv = vv ? Math.max(0, Math.round(innerH - vv.height - vv.offsetTop)) : 0;
        const activeEl = document.activeElement;
        const isComposerFocused = activeEl === textInputEl || activeEl === extGifInputEl;

        if (Math.abs(vw - lastViewportWidth) > 40) {
          lastViewportWidth = vw;
          baselineViewportHeight = Math.max(innerH, vvH);
        } else if (kbFromVv === 0 && !isComposerFocused) {
          baselineViewportHeight = Math.max(innerH, vvH);
        }

        const kbFromResize = (isComposerFocused && baselineViewportHeight - vvH > 110)
          ? Math.max(0, Math.round(baselineViewportHeight - vvH))
          : 0;
        const kbHeight = Math.max(kbFromVv, kbFromResize);
        const kbOpen = kbHeight > 80 || (isComposerFocused && vvH < Math.max(540, baselineViewportHeight - 100));

        if (kbOpen) {
          wasKbOpen = true;
          modalEl.style.setProperty('--cm-vv-height', `${vvH}px`);
          modalEl.style.setProperty('--cm-vv-top', `${vvTop}px`);
          modalEl.style.setProperty('--cm-kb-height', `${kbHeight}px`);
          modalEl.classList.add('is-kb-open');
          panelEl.classList.add('is-kb-open');
          if (isComposerFocused && typeof activeEl?.scrollIntoView === 'function') {
            activeEl.scrollIntoView({ block: 'nearest', inline: 'nearest' });
          }
        } else if (wasKbOpen || modalEl.classList.contains('is-kb-open')) {
          wasKbOpen = false;
          clearCommentsViewportStyles();
          if (sheetPane && !sheetPane.style.transition.includes('none')) {
            sheetPane.style.transform = '';
          }
          if (Math.abs((window.scrollY || 0) - savedScrollY) > 1) {
            window.scrollTo(0, savedScrollY);
          }
        }
      };

      const handleComposerFocus = () => {
        syncKeyboardAvoidance();
        if (pendingRaf) cancelAnimationFrame(pendingRaf);
        pendingRaf = requestAnimationFrame(() => {
          pendingRaf = 0;
          syncKeyboardAvoidance();
        });
        scheduleTimer(syncKeyboardAvoidance, 120);
        scheduleTimer(syncKeyboardAvoidance, 300);
      };

      const handleComposerBlur = () => {
        scheduleTimer(syncKeyboardAvoidance, 90);
        scheduleTimer(syncKeyboardAvoidance, 220);
      };

      window.visualViewport?.addEventListener('resize', syncKeyboardAvoidance, { passive: true });
      window.visualViewport?.addEventListener('scroll', syncKeyboardAvoidance, { passive: true });
      window.addEventListener('resize', syncKeyboardAvoidance, { passive: true });
      textInputEl?.addEventListener('focus', handleComposerFocus);
      textInputEl?.addEventListener('blur', handleComposerBlur);
      textInputEl?.addEventListener('input', () => {
        autoResizeCommentInput();
      });
      extGifInputEl?.addEventListener('focus', handleComposerFocus);
      extGifInputEl?.addEventListener('blur', handleComposerBlur);

      cleanupKeyboardAvoidance = () => {
        if (pinTickerId) {
          window.clearInterval(pinTickerId);
          pinTickerId = 0;
        }
        pendingTimers.forEach((id) => window.clearTimeout(id));
        pendingTimers.clear();
        if (pendingRaf) {
          cancelAnimationFrame(pendingRaf);
          pendingRaf = 0;
        }
        window.visualViewport?.removeEventListener('resize', syncKeyboardAvoidance);
        window.visualViewport?.removeEventListener('scroll', syncKeyboardAvoidance);
        window.removeEventListener('resize', syncKeyboardAvoidance);
        textInputEl?.removeEventListener('focus', handleComposerFocus);
        textInputEl?.removeEventListener('blur', handleComposerBlur);
        extGifInputEl?.removeEventListener('focus', handleComposerFocus);
        extGifInputEl?.removeEventListener('blur', handleComposerBlur);
        clearCommentsViewportStyles();
        applyBackgroundScrollLock(false);
        if (Math.abs((window.scrollY || 0) - savedScrollY) > 1) {
          window.scrollTo(0, savedScrollY);
        }
      };
      const wrappedClose = (...args) => close(...args);

      const updateDraftPreview = () => {
        const src = mediaType === 'gif' && mediaUrl ? mediaUrl : mediaBase64;
        if (!src) {
          draftBox.style.display = 'none';
          draftBox.innerHTML = '';
          return;
        }
        draftBox.style.display = 'flex';
        draftBox.innerHTML = `
          <img src="${escHtml(src)}" style="width:54px; height:54px; border-radius:8px; object-fit:cover;" />
          <span class="accent-note" style="flex:1; font-size:12px;">${mediaType === 'gif' ? localizedText(lang, 'GIF seçildi', 'GIF attached') : localizedText(lang, 'Fotoğraf eklendi', 'Photo attached')}</span>
          <button type="button" class="btn-secondary btn-sm" id="cmClearMediaBtn">${svgIcon('close', 14)}</button>
        `;
        draftBox.querySelector('#cmClearMediaBtn')?.addEventListener('click', () => {
          mediaType = 'none'; mediaBase64 = ''; mediaUrl = '';
          updateDraftPreview();
        });
      };

      const syncCommentCountUi = (nextCount, refreshFeed = false) => {
        currentCommentCount = Math.max(0, Math.trunc(Number(nextCount) || 0));
        feedCommentsCountCache.set(post.postId, currentCommentCount);
        if (titleEl) {
          titleEl.textContent = localizedText(lang, `Yorumlar (${currentCommentCount})`, `Comments (${currentCommentCount})`);
        }
        const previewCntEl = modalEl.querySelector('#cmPostCommentCount');
        if (previewCntEl) previewCntEl.textContent = String(currentCommentCount);
        const previewStatEl = modalEl.querySelector('#cmPostCommentStat');
        if (previewStatEl) previewStatEl.setAttribute('aria-label', `${localizedText(lang, 'Yorumlar', 'Comments')}, ${currentCommentCount}`);
        if (refreshFeed) onRefreshPosts?.();
      };

      const resolveMentionUid = (mention, allComments) => {
        const clean = String(mention || '').replace(/^@+/, '').trim().toLowerCase();
        if (!clean) return '';
        if (String(post.ownerUsername || '').trim().toLowerCase() === clean && post.ownerUid) {
          return post.ownerUid;
        }
        const found = (allComments || []).find((item) => String(item.authorUsername || '').trim().toLowerCase() === clean);
        return found?.authorUid || '';
      };

      const commentLikesMap = getCachedPostCommentLikes(post.postId) || new Map();
      const locallyMutatedCommentIds = new Set();
      let comments = [];
      let commentsLoadedOk = false;

      const getCommentLikeState = (commentId) =>
        commentLikesMap.get(commentId) || { count: 0, likedByMe: false };

      const buildCommentLikeA11yLabel = (state) => {
        const formatted = formatCompactLikeCount(state.count, lang);
        const enNoun = state.count === 1 ? 'like' : 'likes';
        if (state.likedByMe) {
          return formatted
            ? localizedText(lang, `Beğeniyi geri al, ${formatted} beğeni`, `Unlike comment, ${formatted} ${enNoun}`)
            : localizedText(lang, 'Beğeniyi geri al', 'Unlike comment');
        }
        return formatted
          ? localizedText(lang, `Yorumu beğen, ${formatted} beğeni`, `Like comment, ${formatted} ${enNoun}`)
          : localizedText(lang, 'Yorumu beğen', 'Like comment');
      };

      const buildCommentLikeBtnInnerHtml = (state, isReply) => {
        const iconSize = isReply ? 14 : 15;
        const formatted = formatCompactLikeCount(state.count, lang);
        return `
          <span class="comment-like-icon" aria-hidden="true">${svgIcon(state.likedByMe ? 'favoriteFilled' : 'favoriteBorder', iconSize)}</span>
          ${formatted ? `<span class="comment-like-count">${escHtml(formatted)}</span>` : ''}
        `;
      };

      const updateCommentLikeButtonDom = (commentId, { animatePop = false } = {}) => {
        const btn = listEl.querySelector(`[data-cm-like-id="${CSS.escape(commentId)}"]`);
        if (!btn) return;
        const isReply = btn.classList.contains('is-reply');
        const state = getCommentLikeState(commentId);
        const label = buildCommentLikeA11yLabel(state);
        btn.classList.toggle('is-liked', Boolean(state.likedByMe));
        btn.setAttribute('aria-pressed', String(Boolean(state.likedByMe)));
        btn.setAttribute('aria-label', label);
        btn.setAttribute('title', label);
        btn.innerHTML = buildCommentLikeBtnInnerHtml(state, isReply);
        if (animatePop) {
          btn.classList.remove('is-popping');
          void btn.offsetWidth;
          btn.classList.add('is-popping');
          scheduleTimer(() => btn.classList.remove('is-popping'), 340);
        }
      };

      const getActiveCommentPin = () => {
        if (!commentPin || !isPinActive(commentPin, pinClockMs)) return null;
        if (!comments.some((c) => c.commentId === commentPin.commentId)) return null;
        return commentPin;
      };

      pinTickerId = window.setInterval(() => {
        if (!modalEl.isConnected) return;
        const hadActive = Boolean(getActiveCommentPin());
        pinClockMs = Date.now();
        const activeNow = getActiveCommentPin();
        const hasActive = Boolean(activeNow);
        if (hadActive !== hasActive) {
          const prevScroll = listEl ? listEl.scrollTop : 0;
          renderComments();
          if (listEl) listEl.scrollTop = prevScroll;
        } else if (hasActive && activeNow.expiresAtMs > 0) {
          const chip = listEl?.querySelector('.comment-pin-duration-chip');
          if (chip) {
            chip.textContent = formatPinRemainingLabel(activeNow.expiresAtMs, lang, pinClockMs, { compact: false });
          }
        }
      }, 30000);

      modalEl.querySelectorAll('[data-cm-sort]').forEach((btn) => {
        btn.addEventListener('click', () => {
          const nextMode = btn.dataset.cmSort || 'newest';
          if (sortMode === nextMode) return;
          sortMode = nextMode;
          if (nextMode === 'popular') {
            freshTopCommentIds = [];
          }
          modalEl.querySelectorAll('[data-cm-sort]').forEach((b) => {
            const sel = b.dataset.cmSort === sortMode;
            b.classList.toggle('selected', sel);
            b.setAttribute('aria-selected', String(sel));
          });
          renderComments();
          if (listEl) listEl.scrollTop = 0;
        });
      });

      const openPinPickerForComment = (targetComment) => {
        if (!isPostOwner || !targetComment || pinningBusy) return;
        const activePin = getActiveCommentPin();
        const previewAuthor = targetComment.authorUsername
          ? `@${targetComment.authorUsername}`
          : (targetComment.authorDisplayName || localizedText(lang, 'Kullanıcı', 'User'));
        const previewBody = String(targetComment.text || '').trim() || formatReplyPreviewSnippet(targetComment, lang);
        const replacingExisting = Boolean(activePin && activePin.commentId !== targetComment.commentId);
        const initialDur = activePin && activePin.commentId === targetComment.commentId
          ? activePin.durationKey
          : 'permanent';
        openPinDurationPickerModal({
          openModal,
          showToast,
          lang,
          title: localizedText(lang, 'Yorumu Sabitle', 'Pin Comment'),
          previewAuthor,
          previewText: previewBody,
          infoNote: replacingExisting
            ? localizedText(lang, 'Mevcut sabitlenmiş yorumun yerini alacak.', 'This will replace the currently pinned comment.')
            : '',
          initialDurationKey: initialDur,
          onConfirm: async (durKey) => {
            pinningBusy = true;
            try {
              const saved = await pinPostComment(post, targetComment.commentId, durKey);
              commentPin = saved;
              pinClockMs = Date.now();
              renderComments();
              if (listEl) listEl.scrollTop = 0;
              showToast(localizedText(lang, 'Yorum sabitlendi', 'Comment pinned'));
            } finally {
              pinningBusy = false;
            }
          }
        });
      };

      const handleUnpinComment = async () => {
        if (!isPostOwner || pinningBusy) return;
        pinningBusy = true;
        try {
          await unpinPostComment(post);
          commentPin = null;
          renderComments();
          showToast(localizedText(lang, 'Sabitleme kaldırıldı', 'Comment unpinned'));
        } catch (err) {
          showToast(sanitizeErrorMessage(err));
        } finally {
          pinningBusy = false;
        }
      };

      const buildCommentCardHtml = (c, { isReply = false, allComments = [], pinnedInfo = null } = {}) => {
        const cAuthor = c.authorUsername ? `@${c.authorUsername}` : (c.authorDisplayName || localizedText(lang, 'Kullanıcı', 'User'));
        const mSrc = safeCommentMediaSrc(c);
        const canDel = c.authorUid === myUid || post.ownerUid === myUid;
        const isPostAuthor = Boolean(c.authorUid && c.authorUid === post.ownerUid);
        const isHighlighted = Boolean(highlightedCommentId && highlightedCommentId === c.commentId);
        const isPinned = Boolean(pinnedInfo);
        const remLabel = isPinned && pinnedInfo.expiresAtMs > 0
          ? formatPinRemainingLabel(pinnedInfo.expiresAtMs, lang, pinClockMs, { compact: false })
          : '';
        const { mention, body } = extractLeadingReplyMention(c.text || '', isReply);
        const mentionUid = mention ? resolveMentionUid(mention, allComments) : '';
        const likeInfo = getCommentLikeState(c.commentId);
        const likeLabel = buildCommentLikeA11yLabel(likeInfo);

        let bodyHtml = '';
        if (isReply && mention) {
          if (body) {
            const mentionNode = mentionUid
              ? `<button type="button" class="comment-mention-link" data-cm-mention-uid="${escHtml(mentionUid)}">${escHtml(mention)}</button>`
              : `<span class="comment-mention-link is-static">${escHtml(mention)}</span>`;
            bodyHtml = `<div class="comment-body-text is-reply">${mentionNode} ${escHtml(body)}</div>`;
          } else {
            const mentionNode = mentionUid
              ? `<button type="button" class="comment-mention-only" data-cm-mention-uid="${escHtml(mentionUid)}">${svgIcon('reply', 12)} <span>${escHtml(mention)}</span></button>`
              : `<span class="comment-mention-only is-static">${svgIcon('reply', 12)} <span>${escHtml(mention)}</span></span>`;
            bodyHtml = `<div class="comment-mention-row">${mentionNode}</div>`;
          }
        } else if (c.text) {
          bodyHtml = `<div class="comment-body-text${isReply ? ' is-reply' : ''}">${escHtml(c.text)}</div>`;
        }

        const pinRibbonHtml = isPinned
          ? `
            <div class="comment-pin-ribbon">
              <span class="comment-pin-ribbon-ico" aria-hidden="true">${svgIcon('pushPin', 13)}</span>
              <span class="comment-pin-ribbon-label">${localizedText(lang, 'Sabitlenmiş Yorum', 'Pinned Comment')}</span>
              ${remLabel ? `<span class="comment-pin-duration-chip">${escHtml(remLabel)}</span>` : ''}
            </div>
          `
          : '';

        const ownerPinActionsHtml = isPostOwner
          ? (isPinned
            ? `
              <button type="button" class="comment-pin-action-btn is-active" data-cm-pin-change="${escHtml(c.commentId)}">
                ${svgIcon('schedule', 13)}
                <span>${localizedText(lang, 'Süreyi Değiştir', 'Change Duration')}</span>
              </button>
              <button type="button" class="comment-pin-action-btn is-active" data-cm-unpin="${escHtml(c.commentId)}">
                ${svgIcon('pushPin', 13)}
                <span>${localizedText(lang, 'Sabitlemeyi Kaldır', 'Unpin')}</span>
              </button>
            `
            : `
              <button type="button" class="comment-pin-action-btn" data-cm-pin="${escHtml(c.commentId)}">
                ${svgIcon('pushPinOutline', 13)}
                <span>${localizedText(lang, 'Sabitle', 'Pin')}</span>
              </button>
            `)
          : '';

        return `
          <div class="comment-item${isReply ? ' comment-reply-item' : ''}${isPinned ? ' is-pinned' : ''}${isHighlighted ? ' is-highlighted' : ''}" data-comment-id="${escHtml(c.commentId)}">
            <div data-cm-user="${escHtml(c.authorUid)}" style="cursor:pointer; flex-shrink:0;">${avatarCircleHtml(c.authorAvatar, cAuthor, isReply ? 26 : 34)}</div>
            <div class="comment-card-main">
              ${pinRibbonHtml}
              <div class="comment-card-header">
                <div class="comment-author-wrap">
                  <strong class="comment-author-name${isReply ? ' is-reply' : ''}" data-cm-user="${escHtml(c.authorUid)}">${escHtml(cAuthor)}</strong>
                  ${isPostAuthor ? `<span class="comment-author-badge">${escHtml(localizedText(lang, 'Gönderi sahibi', 'Author'))}</span>` : ''}
                </div>
                <span class="comment-meta-right">
                  <span class="muted-note comment-rel-time">${fmtSocialRel(c.createdAtMs)}</span>
                  ${c.authorUid !== myUid ? `<button type="button" class="comment-del-btn" data-cm-report="${escHtml(c.commentId)}" aria-label="${localizedText(lang, 'Şikayet Et', 'Report')}" title="${localizedText(lang, 'Şikayet Et', 'Report')}">${svgIcon('flag', isReply ? 14 : 15)}</button>` : ''}
                  ${canDel ? `<button type="button" class="comment-del-btn" data-cm-del="${escHtml(c.commentId)}" aria-label="${localizedText(lang, 'Sil', 'Delete')}" title="${localizedText(lang, 'Sil', 'Delete')}">${svgIcon('deleteOutline', isReply ? 15 : 16)}</button>` : ''}
                </span>
              </div>
              ${bodyHtml}
              ${mSrc ? `<img class="comment-media-img${isReply ? ' is-reply' : ''}" src="${escHtml(mSrc)}" alt="" />` : ''}
              <div class="comment-footer-actions">
                <button
                  type="button"
                  class="comment-like-btn${isReply ? ' is-reply' : ''}${likeInfo.likedByMe ? ' is-liked' : ''}"
                  data-cm-like-id="${escHtml(c.commentId)}"
                  aria-pressed="${String(Boolean(likeInfo.likedByMe))}"
                  aria-label="${escHtml(likeLabel)}"
                  title="${escHtml(likeLabel)}"
                >${buildCommentLikeBtnInnerHtml(likeInfo, isReply)}</button>
                <button type="button" class="comment-reply-btn${isReply ? ' is-reply' : ''}" data-cm-reply-id="${escHtml(c.commentId)}" title="${localizedText(lang, 'Yanıtla', 'Reply')}">
                  ${svgIcon('reply', isReply ? 13 : 14)}
                  <span>${localizedText(lang, 'Yanıtla', 'Reply')}</span>
                </button>
                ${ownerPinActionsHtml}
              </div>
            </div>
          </div>
        `;
      };

      const renderComments = ({ syncCount = false, refreshFeed = false } = {}) => {
        if (syncCount) {
          syncCommentCountUi(comments.length, refreshFeed);
        } else if (titleEl) {
          titleEl.textContent = localizedText(lang, `Yorumlar (${currentCommentCount})`, `Comments (${currentCommentCount})`);
        }
        if (!comments.length) {
          listEl.innerHTML = `<div class="card muted-note" style="text-align:center; padding:20px;">${localizedText(lang, 'İlk yorumu sen yap, fotoğraf veya GIF gönder!', 'Write the first comment or send a photo/GIF!')}</div>`;
          return;
        }
        const activePin = getActiveCommentPin();
        const likeCountsMap = new Map();
        for (const [cid, st] of commentLikesMap.entries()) {
          likeCountsMap.set(cid, Number(st?.count) || 0);
        }
        const threads = buildSortedCommentThreads(comments, {
          sortMode,
          likeCountsByCommentId: likeCountsMap,
          activePinnedCommentId: activePin?.commentId || null,
          freshTopCommentIds
        });
        listEl.innerHTML = threads.map((thread) => {
          const parent = thread.parent;
          const replies = thread.replies;
          const isExpanded = isCommentThreadExpanded(parent.commentId, replies.length, expandedThreads);
          const toggleLabel = isExpanded
            ? localizedText(lang, 'Yanıtları gizle', 'Hide replies')
            : localizedText(
              lang,
              `${replies.length} yanıtı gör`,
              replies.length === 1 ? 'View 1 reply' : `View ${replies.length} replies`
            );
          const parentPin = activePin && activePin.commentId === parent.commentId ? activePin : null;
          return `
            <div class="comment-thread-group" data-thread-root="${escHtml(parent.commentId)}">
              ${buildCommentCardHtml(parent, { isReply: false, allComments: comments, pinnedInfo: parentPin })}
              ${replies.length ? `
                ${isExpanded ? `
                  <div class="comment-replies-list">
                    ${replies.map((r) => {
                      const replyPin = activePin && activePin.commentId === r.commentId ? activePin : null;
                      return buildCommentCardHtml(r, { isReply: true, allComments: comments, pinnedInfo: replyPin });
                    }).join('')}
                  </div>
                ` : ''}
                <button type="button" class="comment-thread-toggle${isExpanded ? ' is-expanded' : ''}" data-thread-toggle="${escHtml(parent.commentId)}" aria-expanded="${isExpanded}">
                  <span class="comment-thread-dash" aria-hidden="true"></span>
                  <span>${escHtml(toggleLabel)}</span>
                  ${svgIcon(isExpanded ? 'chevronUp' : 'chevronDown', 15)}
                </button>
              ` : ''}
            </div>
          `;
        }).join('');
        listEl.querySelectorAll('[data-cm-user]').forEach((el) => {
          const uid = el.dataset.cmUser;
          const commentObj = comments.find((c) => c.authorUid === uid);
          if (el.querySelector('.user-avatar-circle')) {
            bindLongPressElement(
              el,
              () => openAvatarZoomModal({
                avatarSrc: commentObj?.authorAvatar || '',
                displayName: commentObj?.authorDisplayName || '',
                username: commentObj?.authorUsername || '',
                uid: commentObj?.authorUid || uid || '',
                lang
              }),
              () => { wrappedClose(); onOpenPublicProfile?.(uid, false); }
            );
          } else {
            el.addEventListener('click', () => {
              wrappedClose();
              onOpenPublicProfile?.(uid, false);
            });
          }
        });
        listEl.querySelectorAll('[data-cm-mention-uid]').forEach((btn) => btn.addEventListener('click', () => {
          const uid = btn.dataset.cmMentionUid;
          if (!uid) return;
          wrappedClose();
          onOpenPublicProfile?.(uid, false);
        }));
        listEl.querySelectorAll('.comment-media-img').forEach((imgEl) => {
          imgEl.style.cursor = 'zoom-in';
          imgEl.addEventListener('click', () => {
            const src = imgEl.getAttribute('src') || '';
            if (!src || src.startsWith('data:image/gif;')) return;
            openZoomablePhotoLightbox({ photos: [src], initialIndex: 0, lang });
          });
        });
        listEl.querySelectorAll('[data-cm-like-id]').forEach((btn) => btn.addEventListener('click', async () => {
          const cid = btn.dataset.cmLikeId || '';
          const targetComment = comments.find((item) => item.commentId === cid);
          if (!cid || !targetComment) return;
          let activeUid = getStoredUid();
          if (isCommentLikeInFlight(activeUid, cid)) return;
          let localProf = loadLocalProfile();
          if (!isValidUsername(localProf?.username || '')) {
            const ok = await requireUsernameOrPrompt(
              { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
              localizedText(lang, 'Yorum beğenmek için önce kullanıcı adı oluşturmalısın.', 'Create a username before liking comments.')
            );
            if (!ok) return;
            localProf = loadLocalProfile();
            activeUid = getStoredUid();
          }
          if (!acquireCommentLikeLock(activeUid, cid)) return;
          const startGen = getCommentLikeSessionGeneration();
          const prev = getCommentLikeState(cid);
          const optimistic = applyOptimisticCommentLike(prev);
          commentLikesMap.set(cid, optimistic);
          locallyMutatedCommentIds.add(cid);
          updateCachedCommentLike(post.postId, cid, optimistic);
          updateCommentLikeButtonDom(cid, { animatePop: optimistic.likedByMe });
          try {
            await setCommentLike({
              post,
              comment: targetComment,
              myProfile: localProf,
              desiredLiked: optimistic.likedByMe
            });
          } catch (err) {
            const sameSession = startGen === getCommentLikeSessionGeneration();
            if (sameSession && comments.some((x) => x.commentId === cid)) {
              commentLikesMap.set(cid, prev);
              updateCachedCommentLike(post.postId, cid, prev);
              updateCommentLikeButtonDom(cid, { animatePop: false });
            }
            if (err?.code === 'USERNAME_REQUIRED' || String(err?.message || '').startsWith('USERNAME_REQUIRED:')) {
              await requireUsernameOrPrompt(
                { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
                localizedText(lang, 'Yorum beğenmek için önce kullanıcı adı oluşturmalısın.', 'Create a username before liking comments.')
              );
            } else if (sameSession) {
              showToast(localizedText(
                lang,
                optimistic.likedByMe ? 'Yorum beğenilemedi. Lütfen tekrar dene.' : 'Beğeni kaldırılamadı. Lütfen tekrar dene.',
                optimistic.likedByMe ? 'Could not like comment. Please try again.' : 'Could not remove like. Please try again.'
              ));
            }
          } finally {
            releaseCommentLikeLock(activeUid, cid);
          }
        }));
        listEl.querySelectorAll('[data-cm-reply-id]').forEach((btn) => btn.addEventListener('click', () => {
          const targetId = btn.dataset.cmReplyId || '';
          const targetComment = comments.find((item) => item.commentId === targetId);
          if (!textInputEl || !targetComment) return;
          const handle = targetComment.authorUsername
            ? `@${targetComment.authorUsername}`
            : (targetComment.authorDisplayName || '');
          replyTarget = {
            commentId: targetComment.commentId,
            rootCommentId: resolveRootCommentId(targetComment),
            authorUid: targetComment.authorUid || '',
            authorUsername: targetComment.authorUsername || '',
            authorDisplayName: targetComment.authorDisplayName || '',
            handle,
            previewText: formatReplyPreviewSnippet(targetComment, lang)
          };
          updateReplyBar();
          autoResizeCommentInput();
          textInputEl.focus();
          const len = textInputEl.value.length;
          if (typeof textInputEl.setSelectionRange === 'function') {
            textInputEl.setSelectionRange(len, len);
          }
          handleComposerFocus();
        }));
        listEl.querySelectorAll('[data-thread-toggle]').forEach((btn) => btn.addEventListener('click', () => {
          const rootId = btn.dataset.threadToggle;
          if (!rootId) return;
          const thread = threads.find((t) => t.parent.commentId === rootId);
          const count = thread?.replies?.length || 0;
          const cur = isCommentThreadExpanded(rootId, count, expandedThreads);
          expandedThreads.set(rootId, !cur);
          renderComments();
        }));
        listEl.querySelectorAll('[data-cm-pin], [data-cm-pin-change]').forEach((btn) => btn.addEventListener('click', () => {
          const cid = btn.dataset.cmPin || btn.dataset.cmPinChange || '';
          const targetComment = comments.find((item) => item.commentId === cid);
          if (targetComment) openPinPickerForComment(targetComment);
        }));
        listEl.querySelectorAll('[data-cm-unpin]').forEach((btn) => btn.addEventListener('click', () => {
          handleUnpinComment();
        }));
        listEl.querySelectorAll('[data-cm-report]').forEach((btn) => btn.addEventListener('click', async () => {
          const repId = btn.dataset.cmReport;
          const targetCm = comments.find((item) => item.commentId === repId);
          if (!targetCm) return;
          const okUser = await requireUsernameOrPrompt(
            { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
            localizedText(lang, 'Şikayet göndermek için önce kullanıcı adı oluşturmalısın.', 'Create a username before submitting a report.')
          );
          if (!okUser) return;
          openReportModal({
            openModal,
            showToast,
            lang,
            targetType: 'comment',
            targetId: targetCm.commentId,
            targetOwnerUid: targetCm.authorUid,
            targetOwnerUsername: targetCm.authorUsername || '',
            snapshotText: targetCm.text || '',
            onReported: () => {
              comments = comments.filter((x) => x.commentId !== targetCm.commentId);
              renderComments();
            },
            onBlocked: (blockedUid) => {
              comments = comments.filter((x) => x.authorUid !== blockedUid);
              invalidateFeedBlockedCache();
              renderComments();
            }
          });
        }));
        listEl.querySelectorAll('[data-cm-del]').forEach((btn) => btn.addEventListener('click', async () => {
          const delId = btn.dataset.cmDel;
          try {
            await deletePostComment(post, delId);
            const wasPinnedByOwner = isPostOwner && commentPin?.commentId === delId;
            comments = comments.filter((x) => x.commentId !== delId);
            freshTopCommentIds = freshTopCommentIds.filter((id) => id !== delId);
            commentLikesMap.delete(delId);
            locallyMutatedCommentIds.delete(delId);
            if (wasPinnedByOwner) {
              commentPin = null;
              unpinPostComment(post).catch(() => {});
            }
            if (replyTarget && (replyTarget.commentId === delId || replyTarget.rootCommentId === delId)) {
              replyTarget = null;
              updateReplyBar();
            }
            syncCommentCountUi(adjustCommentCount(currentCommentCount, -1), true);
            renderComments();
          } catch (err) {
            showToast(sanitizeErrorMessage(err));
          }
        }));
      };

      const fetchGen = getCommentLikeSessionGeneration();
      const [commentsRes, likesRes, pinRes] = await Promise.allSettled([
        fetchPostComments(post),
        fetchPostCommentLikes(post.postId),
        fetchCommentPin(post)
      ]);
      if (commentsRes.status === 'fulfilled') {
        comments = commentsRes.value;
        commentsLoadedOk = true;
      } else {
        comments = [];
      }
      if (pinRes.status === 'fulfilled') {
        commentPin = pinRes.value || null;
        pinClockMs = Date.now();
      }
      if (likesRes.status === 'fulfilled' && likesRes.value instanceof Map && fetchGen === getCommentLikeSessionGeneration()) {
        const fetchedLikes = likesRes.value;
        const activeUid = getStoredUid();
        const validIds = new Set(comments.map((c) => c.commentId));
        for (const existingKey of [...commentLikesMap.keys()]) {
          if (!validIds.has(existingKey) && !isCommentLikeInFlight(activeUid, existingKey)) {
            commentLikesMap.delete(existingKey);
          }
        }
        for (const c of comments) {
          if (isCommentLikeInFlight(activeUid, c.commentId) || locallyMutatedCommentIds.has(c.commentId)) continue;
          commentLikesMap.set(c.commentId, fetchedLikes.get(c.commentId) || { count: 0, likedByMe: false });
        }
      }
      renderComments({ syncCount: commentsLoadedOk, refreshFeed: commentsLoadedOk });

      modalEl.querySelector('#cmGifBtn')?.addEventListener('click', () => {
        showGifs = !showGifs;
        gifDrawer.style.display = showGifs ? 'flex' : 'none';
      });
      modalEl.querySelectorAll('[data-gif-id]').forEach((btn) => btn.addEventListener('click', () => {
        const g = presets.find((p) => p.id === btn.dataset.gifId);
        if (!g) return;
        mediaType = 'gif'; mediaBase64 = g.dataUrl; mediaUrl = '';
        showGifs = false; gifDrawer.style.display = 'none';
        updateDraftPreview();
      }));
      modalEl.querySelector('#cmAddExtGifBtn')?.addEventListener('click', () => {
        const raw = modalEl.querySelector('#cmExtGifUrl')?.value || '';
        if (!isSafeExternalGifUrl(raw)) {
          showToast(localizedText(lang, 'Sadece Tenor / Giphy HTTPS linki desteklenir', 'Only Tenor / Giphy HTTPS URLs'));
          return;
        }
        mediaType = 'gif'; mediaBase64 = ''; mediaUrl = raw.trim();
        showGifs = false; gifDrawer.style.display = 'none';
        updateDraftPreview();
      });
      modalEl.querySelector('#cmCamBtn')?.addEventListener('click', async () => {
        const files = await pickFilesFromInput('socialCommentCamInput');
        if (!files[0]) return;
        try {
          await validateSocialImageFile(files[0], { allowGif: false, lang });
          const oriented = await fileToOrientedDataUrl(files[0], 720);
          const url = await compressDataUrlForCloud(oriented, 235000, 720);
          if (url) { mediaType = 'image'; mediaBase64 = url; mediaUrl = ''; updateDraftPreview(); }
        } catch (err) {
          showToast(sanitizeErrorMessage(err, localizedText(lang, 'Fotoğraf açılamadı', 'Could not open image')));
        }
      });
      modalEl.querySelector('#cmGalBtn')?.addEventListener('click', async () => {
        const files = await pickFilesFromInput('socialCommentGalInput');
        const f = files[0];
        if (!f) return;
        try {
          await validateSocialImageFile(f, { allowGif: true, lang });
          if (f.type === 'image/gif' || String(f.name || '').toLowerCase().endsWith('.gif')) {
            if (f.size > 195000) {
              showToast(localizedText(lang, 'GIF en fazla ~250 KB olabilir', 'GIF max size ~250 KB'));
              return;
            }
            const headBytes = new Uint8Array(await f.slice(0, 6).arrayBuffer());
            const gifSig = String.fromCharCode(...headBytes);
            if (gifSig === 'GIF87a' || gifSig === 'GIF89a') {
              const raw = await fileToDataUrl(f);
              if (isSafeGifDataUrl(raw) && raw.length <= 255000) {
                mediaType = 'gif'; mediaBase64 = raw; mediaUrl = ''; updateDraftPreview();
                return;
              }
            }
          }
          const oriented = await fileToOrientedDataUrl(f, 720);
          const url = await compressDataUrlForCloud(oriented, 235000, 720);
          if (url) { mediaType = 'image'; mediaBase64 = url; mediaUrl = ''; updateDraftPreview(); }
        } catch (err) {
          showToast(sanitizeErrorMessage(err, localizedText(lang, 'Fotoğraf açılamadı', 'Could not open image')));
        }
      });
      const submitComment = async () => {
        if (sending) return;
        const ok = await requireUsernameOrPrompt(
          { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
          localizedText(lang, 'Yorum yapmak için önce kullanıcı adı oluşturmalısın.', 'Create a username before commenting.')
        );
        if (!ok) return;
        const acceptedCg = await ensureCommunityGuidelinesConsent({ openModal, showToast, lang });
        if (!acceptedCg) return;
        const text = textInputEl?.value || '';
        const activeReply = replyTarget;
        sending = true;
        try {
          const added = await addPostComment({
            post,
            myProfile: loadLocalProfile(),
            text,
            mediaType,
            mediaBase64,
            mediaUrl,
            replyToCommentId: activeReply?.rootCommentId || '',
            replyToAuthorUid: activeReply?.authorUid || '',
            replyToUsername: activeReply?.authorUsername || '',
            lang,
            onStatus: (msg) => showToast(msg)
          });
          comments = [...comments, added];
          if (!added.parentCommentId && sortMode === 'popular') {
            freshTopCommentIds = [...freshTopCommentIds, added.commentId];
          }
          commentLikesMap.set(added.commentId, { count: 0, likedByMe: false });
          if (added.parentCommentId) {
            expandedThreads.set(added.parentCommentId, true);
          }
          highlightedCommentId = added.commentId;
          syncCommentCountUi(adjustCommentCount(currentCommentCount, +1), true);
          renderComments();
          if (textInputEl) {
            textInputEl.value = '';
            autoResizeCommentInput();
          }
          replyTarget = null;
          updateReplyBar();
          mediaType = 'none'; mediaBase64 = ''; mediaUrl = '';
          updateDraftPreview();
          const addedNode = listEl.querySelector(`[data-comment-id="${CSS.escape(added.commentId)}"]`);
          if (addedNode && typeof addedNode.scrollIntoView === 'function') {
            addedNode.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
          } else {
            listEl.scrollTop = 0;
          }
          scheduleTimer(() => {
            if (highlightedCommentId === added.commentId) {
              highlightedCommentId = '';
              listEl.querySelectorAll('.comment-item.is-highlighted').forEach((n) => n.classList.remove('is-highlighted'));
            }
          }, 1400);
        } catch (err) {
          if (err?.code === 'USERNAME_REQUIRED' || String(err?.message || '').startsWith('USERNAME_REQUIRED:')) {
            await requireUsernameOrPrompt({ openModal, showToast, lang, appState, photoMap, onProfileUpdated });
          } else {
            showToast(sanitizeErrorMessage(err));
          }
        } finally {
          sending = false;
        }
      };
      modalEl.querySelector('#cmSendBtn')?.addEventListener('click', submitComment);
      textInputEl?.addEventListener('keydown', (e) => {
        if (e.key === 'Enter' && !e.shiftKey) {
          e.preventDefault();
          submitComment();
        }
      });
    }
  });
}

// ==========================================
// 5) POST CARD HTML & HANDLERS + SINGLE POST DEEP LINK
// ==========================================
function openPostLikersModal(openModal, postId, lang, trigger, onOpenPublicProfile) {
  const title = localizedText(lang, 'Beğenenler', 'Likes');
  const closeLabel = localizedText(lang, 'Kapat', 'Close');
  openModal({
    title,
    hideCloseX: true,
    panelClass: 'post-likers-modal',
    bodyHtml: `<div class="post-likers-list" data-post-likers-list>
      <div class="post-likers-loading" role="status" aria-label="${localizedText(lang, 'Yükleniyor', 'Loading')}"><span class="dm-voice-spinner"></span></div>
    </div>`,
    footerHtml: `<button type="button" class="post-likers-close" data-post-likers-close>${closeLabel}</button>`,
    onClose: () => { if (trigger.isConnected) trigger.focus(); },
    onMount: async (close, modal) => {
      const panel = modal.querySelector('.post-likers-modal');
      panel.setAttribute('role', 'dialog');
      panel.setAttribute('aria-modal', 'true');
      panel.setAttribute('aria-label', title);
      const button = modal.querySelector('[data-post-likers-close]');
      button.addEventListener('click', close);
      button.focus();
      panel.addEventListener('keydown', (event) => { if (event.key === 'Escape') close(); });
      const list = modal.querySelector('[data-post-likers-list]');
      try {
        const people = await fetchPostLikers(postId);
        if (!modal.isConnected) return;
        if (!people.length) {
          list.textContent = localizedText(lang, 'Henüz beğeni yok.', 'No likes yet.');
          return;
        }
        list.innerHTML = people.map((person) => {
          const name = person.displayName || person.username || localizedText(lang, 'Kullanıcı', 'User');
          return `<div class="post-liker-row" data-liker-uid="${escHtml(person.uid)}" style="cursor:pointer;">
            ${avatarCircleHtml(person.avatarBase64, name, 36)}
            <div class="post-liker-name">
              <strong>${escHtml(name)}</strong>
              ${person.username ? `<span>@${escHtml(person.username)}</span>` : ''}
            </div>
          </div>`;
        }).join('');
        list.querySelectorAll('[data-liker-uid]').forEach((row) => {
          row.addEventListener('click', () => {
            const uid = row.dataset.likerUid;
            if (!uid) return;
            close();
            onOpenPublicProfile?.(uid, false);
          });
        });
      } catch {
        if (modal.isConnected) list.textContent = localizedText(lang, 'Beğenenler yüklenemedi.', 'Could not load likes.');
      }
    }
  });
}

function buildPostCardHtml(post, myUid, likeState, commentCount, lang, savedState = isPostSaved(post.postId), { likeLoaded = true, commentLoaded = true } = {}) {
  const kindMeta = SOCIAL_POST_KINDS.find((k) => k.key === post.postKind) || SOCIAL_POST_KINDS[0];
  const authorLabel = post.ownerDisplayName || post.ownerUsername || 'Dolabım Kullanıcısı';
  const isMine = myUid && post.ownerUid === myUid;
  const canEdit = isMine && canEditPostCaption(post);
  const safeCommentCount = Math.max(0, Math.trunc(Number(commentCount) || 0));
  const isSaved = Boolean(savedState);
  const likeCountNode = likeLoaded
    ? `<span data-post-like-count="${escHtml(post.postId)}">${likeState.count || 0}</span>`
    : `<span class="stat-skeleton stat-skeleton-sm" data-post-like-count="${escHtml(post.postId)}" aria-hidden="true"></span>`;
  const commentCountNode = commentLoaded
    ? `<span data-post-comment-count="${escHtml(post.postId)}">${safeCommentCount}</span>`
    : `<span class="stat-skeleton stat-skeleton-sm" data-post-comment-count="${escHtml(post.postId)}" aria-hidden="true"></span>`;

  return `
    <article class="card social-post-card" data-post-card="${escHtml(post.postId)}">
      <div style="display:flex; align-items:center; justify-content:space-between; gap:8px;">
        <div style="display:flex; align-items:center; gap:10px; flex:1; min-width:0;">
          <span class="avatar-clickable-zoom" data-post-avatar-zoom="${escHtml(post.postId)}" data-post-author="${escHtml(post.ownerUid)}" style="display:inline-flex;">${avatarCircleHtml(post.ownerAvatar, authorLabel, 38)}</span>
          <div style="min-width:0; flex:1; cursor:pointer;" data-post-author="${escHtml(post.ownerUid)}">
            <div style="display:flex; align-items:center; gap:4px;">
              <strong style="font-size:13.5px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${escHtml(authorLabel)}</strong>
              ${post.isPrivatePost ? svgIcon('lock', 13) : ''}
            </div>
            <div class="muted-note" style="font-size:11px;">
              ${post.ownerUsername ? `@${escHtml(post.ownerUsername)} · ` : ''}${fmtSocialRel(post.createdAtMs)}${post.editedAtMs > 0 ? ' · düzenlendi' : ''}
            </div>
          </div>
        </div>
        <div style="display:flex; align-items:center; gap:4px;">
          <span class="chip-pill compact">${escHtml(localizedText(lang, kindMeta.tr, kindMeta.en))}</span>
          <div class="post-menu-wrap">
            <button type="button" class="btn-icon-ghost" data-post-menu="${escHtml(post.postId)}" aria-label="${localizedText(lang, 'İşlemler', 'Actions')}">${svgIcon('moreVert', 18)}</button>
            <div class="post-dropdown-menu hidden" data-post-dropdown="${escHtml(post.postId)}">
              ${!isMine ? `<button type="button" class="post-dropdown-item" data-post-dm-reply="${escHtml(post.postId)}">${svgIcon('reply', 15)} ${localizedText(lang, 'Özel Sohbetten Yanıtla', 'Reply in Chat')}</button>` : ''}
              <button type="button" class="post-dropdown-item" data-post-dm-forward="${escHtml(post.postId)}">${svgIcon('send', 15)} ${localizedText(lang, 'Sohbette Gönder', 'Send in Chat')}</button>
              ${!isMine ? `<button type="button" class="post-dropdown-item danger" data-post-report="${escHtml(post.postId)}">${svgIcon('flag', 15)} ${localizedText(lang, 'Şikayet Et', 'Report')}</button>` : ''}
              ${isMine ? `
                <button type="button" class="post-dropdown-item" data-post-edit="${escHtml(post.postId)}" ${canEdit ? '' : 'disabled'}>${svgIcon('edit', 15)} ${canEdit ? localizedText(lang, `Yazıyı Düzenle (${editRemainingMinutes(post)} dk)`, 'Edit Caption') : localizedText(lang, 'Düzenleme süresi doldu (15 dk)', 'Edit expired (15m)')}</button>
                <button type="button" class="post-dropdown-item danger" data-post-del="${escHtml(post.postId)}">${svgIcon('deleteOutline', 15)} ${localizedText(lang, 'Gönderiyi Sil', 'Delete Post')}</button>
              ` : ''}
            </div>
          </div>
        </div>
      </div>

      ${post.mediaType === 'photo' && post.photos?.length ? (
        post.photos.length === 1 ? `
          <div class="social-media-stage social-single-photo">
            <img src="${escHtml(safeImgSrc(post.photos[0]))}" data-post-zoom-post="${escHtml(post.postId)}" data-post-zoom-idx="0" alt="" draggable="false" />
          </div>
        ` : `
          <div class="social-media-stage">
            <div class="social-carousel" data-carousel="${escHtml(post.postId)}">
              ${post.photos.map((url, idx) => `<div class="social-carousel-slide"><img src="${escHtml(safeImgSrc(url))}" data-post-zoom-post="${escHtml(post.postId)}" data-post-zoom-idx="${idx}" alt="" draggable="false" /></div>`).join('')}
            </div>
            <span class="social-carousel-counter" data-carousel-cnt="${escHtml(post.postId)}">1/${post.photos.length}</span>
          </div>
        `
      ) : post.mediaType === 'video' ? `
        <div class="social-media-stage social-video-poster" data-video-box="${escHtml(post.postId)}">
          ${post.posterBase64 ? `<img src="${escHtml(safeImgSrc(post.posterBase64))}" alt="Video" />` : ''}
          <button type="button" class="social-play-btn" data-post-play="${escHtml(post.postId)}">${svgIcon('playArrow', 30)}</button>
          ${Number(post.videoDurationSec) > 0 ? `<span class="social-video-dur">${Number(post.videoDurationSec)} sn</span>` : ''}
        </div>
      ` : ''}

      ${post.caption ? `<div style="font-size:14px; line-height:1.45; white-space:pre-line;">${escHtml(post.caption)}</div>` : ''}

      ${post.attachedItemName ? `
        <div class="card" style="padding:9px 10px; background:var(--secondary); display:flex; align-items:center; justify-content:space-between; gap:8px;">
          <div style="display:flex; align-items:center; gap:8px; min-width:0; flex:1;">
            <span style="color:var(--accent); display:inline-flex; flex-shrink:0;">${svgIcon('checkroom', 18)}</span>
            <div style="min-width:0;">
              <strong style="font-size:12px; display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${escHtml(post.attachedItemName)}</strong>
              ${post.attachedPriceText ? `<span class="muted-note" style="font-size:11px;">${escHtml(post.attachedPriceText)}</span>` : ''}
            </div>
          </div>
          <button type="button" class="btn-secondary btn-sm" data-post-import="${escHtml(post.postId)}">${svgIcon('bookmarkAdd', 15)} ${localizedText(lang, 'İstek', 'Save')}</button>
        </div>
      ` : ''}

      <div class="social-actions-row">
        <div style="display:flex; align-items:center; gap:14px;">
          <button type="button" class="social-action-btn ${likeState.liked ? 'liked' : ''}" data-post-like="${escHtml(post.postId)}" aria-pressed="${Boolean(likeState.liked)}" aria-label="${localizedText(lang, 'Beğen', 'Like')}, ${Number(likeState.count) || 0}">
            ${svgIcon(likeState.liked ? 'favoriteFilled' : 'favoriteBorder', 20)} ${likeCountNode}
          </button>
          <button type="button" class="social-action-btn" data-post-comments="${escHtml(post.postId)}" aria-label="${localizedText(lang, 'Yorumlar', 'Comments')}, ${safeCommentCount}">
            ${svgIcon('chatBubble', 19)} ${commentCountNode}
          </button>
        </div>
        <div class="social-actions-right">
          <button type="button" class="btn-icon-ghost" data-post-share="${escHtml(post.postId)}" title="${localizedText(lang, 'Paylaş', 'Share')}" aria-label="${localizedText(lang, 'Paylaş', 'Share')}">${svgIcon('share', 18)}</button>
          <button type="button" class="btn-icon-ghost social-bookmark-btn ${isSaved ? 'saved' : ''}" data-post-save="${escHtml(post.postId)}" aria-pressed="${isSaved}" title="${isSaved ? localizedText(lang, 'Kaydedilenlerden çıkar', 'Remove from saved') : localizedText(lang, 'Kaydet', 'Save post')}" aria-label="${isSaved ? localizedText(lang, 'Kaydedilenlerden çıkar', 'Remove from saved') : localizedText(lang, 'Kaydet', 'Save post')}">${svgIcon(isSaved ? 'bookmarkFilled' : 'bookmarkBorder', 19)}</button>
        </div>
      </div>
    </article>
  `;
}

function wirePostCardListeners(container, posts, ctx) {
  const {
    openModal,
    showToast,
    lang,
    S,
    photoMap,
    pickFilesFromInput,
    onOpenPublicProfile,
    onReplyPostInDm,
    onForwardPostInDm,
    onProfileUpdated,
    onRefreshPosts,
    appState,
    savePhotoDataUrl,
    createId,
    commitState,
    syncPhotosAndPersonalProfile
  } = ctx;

  container.querySelectorAll('.social-carousel[data-carousel]').forEach((track) => {
    const postId = track.dataset.carousel;
    const badge = container.querySelector(`.social-carousel-counter[data-carousel-cnt="${CSS.escape(postId)}"]`);
    if (!badge) return;
    const total = track.children.length;
    track.addEventListener('scroll', () => {
      const w = track.clientWidth || 1;
      const idx = Math.max(0, Math.min(total - 1, Math.round(track.scrollLeft / w)));
      badge.textContent = `${idx + 1}/${total}`;
    }, { passive: true });
  });
  container.querySelectorAll('[data-post-avatar-zoom]').forEach((el) => {
    const post = posts.find((p) => p.postId === el.dataset.postAvatarZoom);
    if (!post) return;
    bindLongPressElement(
      el,
      () => openAvatarZoomModal({
        avatarSrc: post.ownerAvatar || '',
        displayName: post.ownerDisplayName || '',
        username: post.ownerUsername || '',
        uid: post.ownerUid || '',
        lang
      }),
      () => onOpenPublicProfile?.(post.ownerUid, false)
    );
  });
  container.querySelectorAll('[data-post-author]:not([data-post-avatar-zoom])').forEach((el) => el.addEventListener('click', () => {
    onOpenPublicProfile?.(el.dataset.postAuthor, false);
  }));
  const closeAllDropdowns = () => {
    container.querySelectorAll('[data-post-dropdown]').forEach((m) => m.classList.add('hidden'));
  };
  container.querySelectorAll('[data-post-menu]').forEach((btn) => btn.addEventListener('click', (e) => {
    e.stopPropagation();
    const target = container.querySelector(`[data-post-dropdown="${CSS.escape(btn.dataset.postMenu)}"]`);
    const willOpen = target?.classList.contains('hidden');
    closeAllDropdowns();
    if (willOpen) target?.classList.remove('hidden');
  }));
  if (!container.dataset.dropdownBound) {
    container.dataset.dropdownBound = '1';
    container.addEventListener('click', () => {
      container.querySelectorAll('[data-post-dropdown]').forEach((m) => m.classList.add('hidden'));
    });
  }
  container.querySelectorAll('[data-post-dm-reply]').forEach((btn) => btn.addEventListener('click', (e) => {
    e.stopPropagation();
    closeAllDropdowns();
    const post = posts.find((p) => p.postId === btn.dataset.postDmReply);
    if (post) onReplyPostInDm?.(post);
  }));
  container.querySelectorAll('[data-post-dm-forward]').forEach((btn) => btn.addEventListener('click', (e) => {
    e.stopPropagation();
    closeAllDropdowns();
    const post = posts.find((p) => p.postId === btn.dataset.postDmForward);
    if (post) onForwardPostInDm?.(post);
  }));
  container.querySelectorAll('[data-post-zoom-post]').forEach((img) => img.addEventListener('click', () => {
    const post = posts.find((p) => p.postId === img.dataset.postZoomPost);
    if (!post?.photos?.length) return;
    const idx = Math.max(0, Math.min(post.photos.length - 1, Number(img.dataset.postZoomIdx) || 0));
    openZoomablePhotoLightbox({
      photos: post.photos,
      initialIndex: idx,
      title: post.ownerDisplayName || post.ownerUsername || '',
      lang
    });
  }));
  container.querySelectorAll('[data-post-play]').forEach((btn) => btn.addEventListener('click', async () => {
    const post = posts.find((p) => p.postId === btn.dataset.postPlay);
    if (!post) return;
    btn.disabled = true;
    const box = container.querySelector(`[data-video-box="${CSS.escape(post.postId)}"]`);
    try {
      const blobUrl = await loadPostVideoBlobUrl(post);
      if (box) {
        box.innerHTML = `<video src="${escHtml(blobUrl)}" controls playsinline autoplay loop style="width:100%; height:100%; object-fit:contain; background:#000;"></video>`;
      }
    } catch (err) {
      btn.disabled = false;
      showToast(sanitizeErrorMessage(err));
    }
  }));
  container.querySelectorAll('[data-post-like]').forEach((btn) => {
    const post = posts.find((p) => p.postId === btn.dataset.postLike);
    if (!post) return;
    const showLikers = () => openPostLikersModal(openModal, post.postId, lang, btn, onOpenPublicProfile);
    bindLongPressElement(btn, showLikers);
    btn.addEventListener('keydown', (event) => {
      if (event.key !== 'ContextMenu' && !(event.shiftKey && event.key === 'F10')) return;
      event.preventDefault();
      if (!event.repeat) showLikers();
    });
    let toggling = false;
    btn.addEventListener('click', async (event) => {
      if (event.defaultPrevented || toggling) return;
      toggling = true;
      try {
        const ok = await requireUsernameOrPrompt(
          { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
          localizedText(lang, 'Gönderi beğenmek için önce kullanıcı adı oluşturmalısın.', 'Create a username before liking posts.')
        );
        if (!ok) return;
        const likedNow = await togglePostLike(post, loadLocalProfile());
        const prev = feedLikesCache.get(post.postId) || { count: 0, liked: false };
        feedLikesCache.set(post.postId, {
          liked: likedNow,
          count: Math.max(0, prev.count + (likedNow === prev.liked ? 0 : likedNow ? 1 : -1))
        });
        onRefreshPosts?.();
      } catch (err) {
        if (err?.code === 'USERNAME_REQUIRED' || String(err?.message || '').startsWith('USERNAME_REQUIRED:')) {
          await requireUsernameOrPrompt({ openModal, showToast, lang, appState, photoMap, onProfileUpdated });
        } else {
          showToast(sanitizeErrorMessage(err));
        }
      } finally {
        toggling = false;
      }
    });
  });
  container.querySelectorAll('[data-post-comments]').forEach((btn) => btn.addEventListener('click', () => {
    const post = posts.find((p) => p.postId === btn.dataset.postComments);
    if (!post) return;
    openPostCommentsModal({ post, openModal, showToast, lang, S, appState, photoMap, onProfileUpdated, pickFilesFromInput, onOpenPublicProfile, onRefreshPosts });
  }));
  container.querySelectorAll('[data-post-share]').forEach((btn) => btn.addEventListener('click', async () => {
    const post = posts.find((p) => p.postId === btn.dataset.postShare);
    if (!post) return;
    const url = buildSharePostUrl(post);
    if (navigator.share) await navigator.share({ title: 'Dolabım', url }).catch(() => {});
    else await navigator.clipboard?.writeText(url).catch(() => {});
    showToast(localizedText(lang, 'Gönderi linki kopyalandı', 'Post link copied'));
  }));
  container.querySelectorAll('[data-post-save]').forEach((btn) => btn.addEventListener('click', () => {
    const post = posts.find((p) => p.postId === btn.dataset.postSave);
    if (!post) return;
    const savedNow = toggleSavedPost(post);
    if (savedNow) {
      savedPostsCache = [post, ...savedPostsCache.filter((x) => x.postId !== post.postId)];
    } else {
      savedPostsCache = savedPostsCache.filter((x) => x.postId !== post.postId);
    }
    btn.classList.toggle('saved', savedNow);
    btn.setAttribute('aria-pressed', String(savedNow));
    btn.innerHTML = svgIcon(savedNow ? 'bookmarkFilled' : 'bookmarkBorder', 19);
    btn.classList.remove('bookmark-pop');
    void btn.offsetWidth;
    btn.classList.add('bookmark-pop');
    showToast(savedNow
      ? localizedText(lang, 'Gönderi kaydedildi', 'Post saved')
      : localizedText(lang, 'Kaydedilenlerden çıkarıldı', 'Removed from saved'));
    if (feedActiveFilter === 'SAVED' && !savedNow) {
      onRefreshPosts?.();
    }
  }));
  container.querySelectorAll('[data-post-edit]').forEach((btn) => btn.addEventListener('click', () => {
    closeAllDropdowns();
    const post = posts.find((p) => p.postId === btn.dataset.postEdit);
    if (!post) return;
    openModal({
      title: localizedText(lang, `Yazıyı Düzenle (${editRemainingMinutes(post)} dk kaldı)`, 'Edit Caption'),
      bodyHtml: `<textarea id="epCapInput" class="input-field" rows="4" maxlength="800">${escHtml(post.caption || '')}</textarea>`,
      footerHtml: `<div class="btn-row" style="width:100%;"><button type="button" class="btn-secondary" id="epCancel" style="flex:1;">${escHtml(S().close)}</button><button type="button" class="btn-primary" id="epSave" style="flex:1;">${escHtml(S().save)}</button></div>`,
      onMount: (close, m) => {
        m.querySelector('#epCancel')?.addEventListener('click', close);
        let epBusy = false;
        m.querySelector('#epSave')?.addEventListener('click', async () => {
          if (epBusy) return;
          epBusy = true;
          const saveBtn = m.querySelector('#epSave');
          if (saveBtn) saveBtn.disabled = true;
          try {
            const updated = await editPostCaption(post, m.querySelector('#epCapInput').value);
            feedPostsCache = feedPostsCache.map((x) => (x.postId === updated.postId ? updated : x));
            savedPostsCache = savedPostsCache.map((x) => (x.postId === updated.postId ? updated : x));
            close();
            showToast(localizedText(lang, 'Yazı güncellendi', 'Caption updated'));
            onRefreshPosts?.();
          } catch (err) {
            showToast(sanitizeErrorMessage(err));
          } finally {
            epBusy = false;
            if (saveBtn) saveBtn.disabled = false;
          }
        });
      }
    });
  }));
  container.querySelectorAll('[data-post-report]').forEach((btn) => btn.addEventListener('click', async () => {
    closeAllDropdowns();
    const post = posts.find((p) => p.postId === btn.dataset.postReport);
    if (!post) return;
    const okUser = await requireUsernameOrPrompt(
      { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
      localizedText(lang, 'Şikayet göndermek için önce kullanıcı adı oluşturmalısın.', 'Create a username before submitting a report.')
    );
    if (!okUser) return;
    openReportModal({
      openModal,
      showToast,
      lang,
      targetType: post.isPrivatePost ? 'private_post' : 'post',
      targetId: post.postId,
      targetOwnerUid: post.ownerUid,
      targetOwnerUsername: post.ownerUsername || '',
      snapshotText: post.caption || post.attachedItemName || '',
      onReported: () => {
        feedPostsCache = feedPostsCache.filter((x) => x.postId !== post.postId);
        savedPostsCache = savedPostsCache.filter((x) => x.postId !== post.postId);
        onRefreshPosts?.();
      },
      onBlocked: (blockedUid) => {
        feedPostsCache = feedPostsCache.filter((x) => x.ownerUid !== blockedUid);
        savedPostsCache = savedPostsCache.filter((x) => x.ownerUid !== blockedUid);
        invalidateFeedBlockedCache();
        onRefreshPosts?.();
      }
    });
  }));
  container.querySelectorAll('[data-post-del]').forEach((btn) => btn.addEventListener('click', async () => {
    closeAllDropdowns();
    const post = posts.find((p) => p.postId === btn.dataset.postDel);
    if (!post) return;
    if (!window.confirm(localizedText(lang, 'Bu gönderiyi silmek istiyor musun?', 'Delete this post?'))) return;
    try {
      await deleteSocialPost(post);
      feedPostsCache = feedPostsCache.filter((x) => x.postId !== post.postId);
      savedPostsCache = savedPostsCache.filter((x) => x.postId !== post.postId);
      removeSavedPostRef(post.postId);
      showToast(localizedText(lang, 'Gönderi silindi', 'Post deleted'));
      onRefreshPosts?.();
    } catch (err) {
      showToast(sanitizeErrorMessage(err));
    }
  }));
  container.querySelectorAll('[data-post-import]').forEach((btn) => btn.addEventListener('click', async () => {
    if (btn.disabled) return;
    const post = posts.find((p) => p.postId === btn.dataset.postImport);
    if (!post) return;
    btn.disabled = true;
    try {
      await importRemoteGarmentLocally({
        itemData: {
          name: post.attachedItemName,
          category: post.attachedCategory || 'TOP',
          priceText: post.attachedPriceText,
          productUrl: post.attachedProductUrl,
          photos: post.photos?.length ? [post.photos[0]] : (post.posterBase64 ? [post.posterBase64] : [])
        },
        asWishlist: true,
        appState,
        savePhotoDataUrl,
        createId,
        commitState,
        syncPhotosAndPersonalProfile,
        lang
      });
      showToast(localizedText(lang, 'İstek listene eklendi!', 'Added to wishlist!'));
    } catch (err) {
      showToast(sanitizeErrorMessage(err));
    } finally {
      btn.disabled = false;
    }
  }));
}

export function renderSocialFeedTab(ctx) {
  const {
    mainContent,
    appState,
    photoMap,
    unreadActivityCount = 0,
    unreadDmCount = 0,
    lang = 'TR',
    S,
    openModal,
    showToast,
    onOpenActivity,
    onOpenDiscover,
    onOpenDmInbox,
    onOpenProfile,
    onOpenPublicProfile,
    onProfileUpdated,
    pickFilesFromInput
  } = ctx;
  const st = S();
  const profile = loadLocalProfile();

  const drawFeed = () => {
    const myUid = getStoredUid();
    const isSavedTab = feedActiveFilter === 'SAVED';
    let list;
    if (isSavedTab) {
      const savedRefs = loadSavedPostRefs();
      const cacheById = new Map([
        ...feedPostsCache.map((p) => [p.postId, p]),
        ...savedPostsCache.map((p) => [p.postId, p])
      ]);
      list = savedRefs.map((r) => cacheById.get(r.postId)).filter(Boolean);
    } else {
      list = feedPostsCache.filter((p) => {
        if (feedActiveFilter === 'ALL' || feedActiveFilter === 'FOLLOWING') return true;
        if (feedActiveFilter === 'video') return p.mediaType === 'video';
        return p.postKind === feedActiveFilter;
      });
    }
    const isInitialLoading = isSavedTab ? (!savedLoadedOnce && !list.length) : !feedLoadedOnce;

    mainContent.innerHTML = `
      <div class="screen-pad">
        <div class="page-header">
          <div style="min-width:0; flex:1;">
            <h2 class="page-title"><span class="winter-title-wrap">${escHtml(st.tabSocial || 'Sosyal')}${santaHatBadgeHtml()}</span></h2>
            <p class="page-subtitle">${localizedText(lang, 'Kombinler, yeni parçalar & stil akışı', 'Outfits, new pieces & style stream')}</p>
          </div>
          <div class="social-header-actions">
            <button type="button" class="social-discover-btn" id="fDiscoverBtn" title="${localizedText(lang, 'Keşfet & Ara', 'Discover & Search')}" aria-label="${localizedText(lang, 'Keşfet & Ara', 'Discover & Search')}">${svgIcon('search', 16)} <span>${localizedText(lang, 'Keşfet', 'Discover')}</span></button>
            ${activityHeartButtonHtml('fActivityBtn', unreadActivityCount)}
            ${chatInboxButtonHtml('fChatBtn', unreadDmCount)}
            ${profileIconButtonHtml('fProfileBtn', profile)}
          </div>
        </div>
      </div>

      <div class="chip-row" id="fFilterChips">
        ${FEED_FILTERS.map((f) => `
          <button type="button" class="chip-pill ${feedActiveFilter === f.id ? 'selected' : ''}" data-ff="${escHtml(f.id)}">${escHtml(localizedText(lang, f.tr, f.en))}</button>
        `).join('')}
        <button type="button" class="icon-btn" id="fRefreshBtn" title="Yenile">${svgIcon('refresh', 18)}</button>
      </div>

      <div class="stack" id="fPostsMount">
        ${renderBanBannerHtml(getCachedActiveBan(myUid), lang)}
        ${!isSavedTab && feedLoadError ? `<div class="card muted-note" role="alert">${escHtml(feedLoadError)}</div>` : ''}
        ${isInitialLoading ? `
          <div class="card muted-note" style="text-align:center; padding:28px;">${localizedText(lang, isSavedTab ? 'Kaydedilenler yükleniyor...' : 'Sosyal akış yükleniyor...', isSavedTab ? 'Loading saved posts...' : 'Loading feed...')}</div>
        ` : !isSavedTab && feedLoadError && !list.length ? '' : list.length === 0 ? (
          isSavedTab ? `
            <div class="card" id="fSavedEmptyState" style="text-align:center; padding:28px 22px; display:flex; flex-direction:column; gap:10px; align-items:center;">
              <span style="color:var(--ink-muted); display:inline-flex;">${svgIcon('bookmarkBorder', 32)}</span>
              <strong>${localizedText(lang, 'Henüz kaydettiğin bir gönderi yok', 'No saved posts yet')}</strong>
              <span class="muted-note">${localizedText(lang, 'Beğendiğin kombin ve gönderileri yer imi ikonuyla kaydedip buradan kolayca bulabilirsin.', 'Tap the bookmark icon on posts to save and revisit them here.')}</span>
            </div>
          ` : `
            <div class="card" style="text-align:center; padding:26px; display:flex; flex-direction:column; gap:10px; align-items:center;">
              <strong>${localizedText(lang, 'Bu akışta henüz gönderi yok', 'No posts yet')}</strong>
              <span class="muted-note">${localizedText(lang, 'İlk kombini, fotoğrafı veya videoyu sen paylaş!', 'Share the first outfit, photo or video!')}</span>
              <button type="button" class="btn-primary btn-sm" id="fEmptyCreateBtn">${localizedText(lang, 'İlk Gönderini Paylaş', 'Share First Post')}</button>
            </div>
          `
        ) : list.map((p) => buildPostCardHtml(
          p,
          myUid,
          feedLikesCache.get(p.postId) || { count: 0, liked: false },
          getResolvedCommentCount(p),
          lang,
          isPostSaved(p.postId),
          {
            likeLoaded: feedLikesCache.has(p.postId),
            commentLoaded: feedCommentsCountCache.has(p.postId) || Number(p.commentCount) > 0
          }
        )).join('')}
      </div>
    `;

    document.getElementById('fDiscoverBtn')?.addEventListener('click', () => onOpenDiscover?.());
    document.getElementById('fEmptyCreateBtn')?.addEventListener('click', openCreator);
    document.getElementById('fActivityBtn')?.addEventListener('click', onOpenActivity);
    document.getElementById('fChatBtn')?.addEventListener('click', () => onOpenDmInbox?.());
    document.getElementById('fProfileBtn')?.addEventListener('click', () => onOpenProfile?.('preview'));
    document.getElementById('fRefreshBtn')?.addEventListener('click', () => {
      if (feedActiveFilter === 'SAVED') reloadSavedCloud();
      else reloadCloud();
    });
    document.querySelectorAll('#fFilterChips [data-ff]').forEach((b) => b.addEventListener('click', () => {
      const prevFollowing = feedActiveFilter === 'FOLLOWING';
      feedActiveFilter = b.dataset.ff;
      if (feedActiveFilter === 'SAVED') {
        drawFeed();
        reloadSavedCloud();
      } else if ((feedActiveFilter === 'FOLLOWING') !== prevFollowing) {
        reloadCloud();
      } else {
        drawFeed();
      }
    }));

    const postsMount = document.getElementById('fPostsMount');
    if (postsMount && list.length) {
      wirePostCardListeners(postsMount, list, { ...ctx, onRefreshPosts: drawFeed });
    }
  };

  const hydratePostsStatsParallel = async (postsList, isStillActive) => {
    await Promise.allSettled(postsList.slice(0, 20).map(async (p) => {
      const [likeRes, commentRes] = await Promise.allSettled([
        fetchPostLikeState(p.postId),
        fetchPostCommentCount(p)
      ]);
      const stLike = likeRes.status === 'fulfilled' ? likeRes.value : (feedLikesCache.get(p.postId) || { count: 0, liked: false });
      feedLikesCache.set(p.postId, stLike);
      if (commentRes.status === 'fulfilled' && commentRes.value !== null && commentRes.value !== undefined) {
        feedCommentsCountCache.set(p.postId, commentRes.value);
      } else if (!feedCommentsCountCache.has(p.postId)) {
        feedCommentsCountCache.set(p.postId, Math.max(0, Number(p.commentCount) || 0));
      }
      if (!isStillActive()) return;
      const card = mainContent.querySelector(`[data-post-card="${CSS.escape(p.postId)}"]`);
      if (card) {
        const likeBtn = card.querySelector(`[data-post-like="${CSS.escape(p.postId)}"]`);
        if (likeBtn) {
          likeBtn.classList.toggle('liked', Boolean(stLike.liked));
          likeBtn.setAttribute('aria-pressed', String(Boolean(stLike.liked)));
          likeBtn.innerHTML = `${svgIcon(stLike.liked ? 'favoriteFilled' : 'favoriteBorder', 20)} <span data-post-like-count="${escHtml(p.postId)}">${stLike.count || 0}</span>`;
        }
        const cEl = card.querySelector(`[data-post-comment-count="${CSS.escape(p.postId)}"]`);
        if (cEl) {
          cEl.classList.remove('stat-skeleton', 'stat-skeleton-sm');
          cEl.removeAttribute('aria-hidden');
          cEl.textContent = String(getResolvedCommentCount(p));
        }
      }
    }));
  };

  const reloadSavedCloud = async () => {
    const req = ++savedRequest;
    try {
      const loaded = await fetchSavedPostsFresh(feedPostsCache);
      if (req !== savedRequest) return;
      savedPostsCache = loaded;
      savedLoadedOnce = true;
      if (mainContent.querySelector('#fPostsMount')) drawFeed();
      await hydratePostsStatsParallel(loaded, () => req === savedRequest && Boolean(mainContent.querySelector('#fPostsMount')));
    } catch {
      if (req !== savedRequest) return;
      savedLoadedOnce = true;
      if (mainContent.querySelector('#fPostsMount')) drawFeed();
    }
  };

  const openCreator = async () => {
    const ok = await requireUsernameOrPrompt(
      { openModal, showToast, lang, appState, photoMap, onProfileUpdated },
      localizedText(lang, 'Gönderi paylaşmak için önce kullanıcı adı oluşturmalısın.', 'Create a username before posting.')
    );
    if (!ok) return;
    openCreatePostModal({
      items: appState.items || [],
      openModal,
      showToast,
      lang,
      S,
      pickFilesFromInput,
      onCreated: () => drawFeed()
    });
  };

  const reloadCloud = async () => {
    const request = ++feedRequest;
    fetchMyBanStatus().then((ban) => {
      if (ban && request === feedRequest && mainContent.querySelector('#fPostsMount')) drawFeed();
    }).catch(() => {});
    try {
      const loaded = await fetchFeedPosts({ followingOnly: feedActiveFilter === 'FOLLOWING' });
      if (request !== feedRequest) return;
      feedLoadError = '';
      feedPostsCache = loaded;
      feedLoadedOnce = true;
      if (mainContent.querySelector('#fPostsMount')) drawFeed();
      await hydratePostsStatsParallel(loaded, () => request === feedRequest && Boolean(mainContent.querySelector('#fPostsMount')));
    } catch (err) {
      if (request !== feedRequest) return;
      feedLoadError = sanitizeErrorMessage(err);
      feedLoadedOnce = true;
      if (mainContent.querySelector('#fPostsMount')) drawFeed();
    }
  };

  drawFeed();
  if (feedActiveFilter === 'SAVED') reloadSavedCloud();
  else if (!feedLoadedOnce) reloadCloud();
}

export function openSinglePostModal(ctx) {
  const { postId, ownerUid = '', openModal, showToast, lang = 'TR', S, onOpenPublicProfile } = ctx;
  openModal({
    title: localizedText(lang, 'Paylaşılan Gönderi', 'Shared Post'),
    fullscreen: true,
    bodyHtml: `<div id="spMount" style="display:flex; flex-direction:column; gap:12px;"><div class="card muted-note" style="text-align:center; padding:26px;">${localizedText(lang, 'Gönderi yükleniyor...', 'Loading post...')}</div></div>`,
    footerHtml: `<button type="button" class="btn-secondary" id="spCloseBtn" style="width:100%;">${escHtml(S().close)}</button>`,
    onMount: async (close, modalEl) => {
      modalEl.querySelector('#spCloseBtn')?.addEventListener('click', close);
      const mount = modalEl.querySelector('#spMount');
      try {
        const p = await fetchSinglePost(postId, ownerUid);
        if (!p) {
          mount.innerHTML = `<div class="card muted-note" style="text-align:center; padding:26px;">${localizedText(lang, 'Bu gönderi bulunamadı veya gizli bir hesaba ait.', 'Post not found or private.')}</div>`;
          return;
        }
        const [stLike, cCount] = await Promise.all([
          fetchPostLikeState(p.postId).catch(() => ({ count: 0, liked: false })),
          fetchPostCommentCount(p).catch(() => null)
        ]);
        feedLikesCache.set(p.postId, stLike);
        if (cCount !== null) feedCommentsCountCache.set(p.postId, cCount);
        const renderSingle = () => {
          mount.innerHTML = buildPostCardHtml(p, getStoredUid(), feedLikesCache.get(p.postId) || stLike, getResolvedCommentCount(p), lang);
          wirePostCardListeners(mount, [p], {
            ...ctx,
            onOpenPublicProfile: (u, fl) => { close(); onOpenPublicProfile?.(u, fl); },
            onRefreshPosts: renderSingle
          });
        };
        renderSingle();
      } catch (err) {
        mount.innerHTML = `<div class="card muted-note">${escHtml(sanitizeErrorMessage(err))}</div>`;
      }
    }
  });
}

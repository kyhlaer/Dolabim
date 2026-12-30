// Web UGC Safety Modals: Community Guidelines Consent, Report Flow, Ban/Mute Banner & Account Deletion
// 1:1 parity with Android SafetyDialogs.kt

import { localizedText } from './constants.js';
import { svgIcon } from './icons.js';
import { escHtml } from './security.js';
import { getAuthAccountState, ensureFirebaseAuth } from './analytics.js';
import { blockUser, loadLocalProfile } from './social.js';
import {
  REPORT_REASONS,
  deleteCurrentAccountPermanently,
  ensureCommunityGuidelinesAcceptedState,
  formatBanStatusMessage,
  isBanActive,
  lookupCurrentAccountProviders,
  recordCommunityGuidelinesAcceptance,
  submitUgcReport
} from './safety-guard.js';

export function renderBanBannerHtml(ban, lang = 'TR') {
  if (!ban || !isBanActive(ban)) return '';
  const msg = formatBanStatusMessage(ban, lang);
  const title = ban.mode === 'banned'
    ? localizedText(lang, 'Sosyal Erişim Kısıtlı', 'Social Access Restricted')
    : localizedText(lang, 'Hesabın Geçici Olarak Susturuldu', 'Account Temporarily Muted');
  return `
    <div class="card" role="alert" style="background:rgba(220,38,38,0.10); border-color:rgba(220,38,38,0.45); display:flex; align-items:flex-start; gap:10px; padding:12px 14px;">
      <span style="color:var(--danger-vivid, #DC2626); display:inline-flex; flex-shrink:0; margin-top:2px;">${svgIcon('warning', 20)}</span>
      <div style="flex:1; min-width:0; display:flex; flex-direction:column; gap:3px;">
        <strong style="font-size:13px; color:var(--danger-vivid, #DC2626);">${escHtml(title)}</strong>
        <span style="font-size:12px; line-height:1.45; color:var(--ink);">${escHtml(msg)}</span>
      </div>
    </div>
  `;
}

export async function ensureCommunityGuidelinesConsent({ openModal, showToast, lang = 'TR' } = {}) {
  const already = await ensureCommunityGuidelinesAcceptedState();
  if (already) return true;
  if (typeof openModal !== 'function') return true;

  return new Promise((resolve) => {
    let settled = false;
    const done = (ok) => {
      if (settled) return;
      settled = true;
      resolve(Boolean(ok));
    };

    openModal({
      title: localizedText(lang, 'Topluluk Kuralları', 'Community Guidelines'),
      onClose: () => done(false),
      bodyHtml: `
        <div class="card" style="background:var(--accent-soft); border-color:var(--accent); display:flex; align-items:flex-start; gap:10px;">
          <span style="color:var(--accent); display:inline-flex; flex-shrink:0; margin-top:2px;">${svgIcon('shield', 20)}</span>
          <div style="font-size:12.5px; line-height:1.5; color:var(--ink);">
            <strong>${localizedText(lang, 'Güvenli ve Saygılı Bir Stil Topluluğu', 'A Safe & Respectful Style Community')}</strong><br/>
            ${localizedText(
              lang,
              'Dolabım Sosyal alanında herkes için güvenli bir ortam sağlamak amacıyla aşağıdaki kurallara sıfır tolerans uygulanır:',
              'To keep Dolabım Social safe for everyone, we enforce a zero-tolerance policy against the following:'
            )}
          </div>
        </div>
        <ul style="margin:6px 0 6px 18px; padding:0; display:flex; flex-direction:column; gap:6px; font-size:12.5px; line-height:1.45; color:var(--ink);">
          <li>${localizedText(lang, 'Çıplaklık, cinsel içerik veya müstehcen paylaşımlar kesinlikle yasaktır.', 'Nudity, sexual content, or explicit material is strictly prohibited.')}</li>
          <li>${localizedText(lang, 'Şiddet, tehdit, nefret söylemi, küfür, hakaret ve tacize izin verilmez.', 'Violence, threats, hate speech, profanity, harassment, or bullying are not allowed.')}</li>
          <li>${localizedText(lang, 'Spam, dolandırıcılık, yasa dışı bahis ve zararlı bağlantılar engellenir.', 'Spam, scams, illegal gambling, and malicious links are blocked.')}</li>
          <li>${localizedText(lang, 'Çocuk güvenliği ihlallerine karşı mutlak sıfır tolerans uygulanır ve ihlal eden hesaplar kalıcı olarak kapatılır.', 'Zero tolerance applies to child safety violations; offending accounts are permanently terminated.')}</li>
        </ul>
        <p class="muted-note" style="margin:4px 0; font-size:11.5px; line-height:1.45;">
          ${localizedText(
            lang,
            'Rahatsız edici içerikleri tek dokunuşla şikayet edebilir ve ilgili kullanıcıları engelleyebilirsin. İhlal eden hesaplar kalıcı olarak kapatılır.',
            'You can report objectionable content and block users with one tap. Accounts violating these rules are permanently suspended.'
          )}
          <a href="./privacy.html" target="_blank" rel="noopener noreferrer" style="color:var(--accent); font-weight:600; margin-left:4px;">${localizedText(lang, 'Gizlilik & Kurallar', 'Privacy & Guidelines')}</a>
          <a href="./child-safety.html" target="_blank" rel="noopener noreferrer" style="color:var(--accent); font-weight:600; margin-left:8px;">${localizedText(lang, 'Çocuk Güvenliği', 'Child Safety')}</a>
        </p>
        <label style="display:flex; align-items:flex-start; gap:8px; cursor:pointer; font-size:12.5px; padding:6px 2px;">
          <input type="checkbox" id="cgAcceptCheck" style="margin-top:2px; width:17px; height:17px; accent-color:var(--accent);" />
          <span>${localizedText(lang, 'Topluluk Kurallarını ve sıfır tolerans politikasını okudum, kabul ediyorum.', 'I have read and agree to the Community Guidelines and zero-tolerance policy.')}</span>
        </label>
      `,
      footerHtml: `
        <button type="button" class="btn-secondary" id="cgCancelBtn" style="flex:1;">${localizedText(lang, 'Vazgeç', 'Cancel')}</button>
        <button type="button" class="btn-primary" id="cgAcceptBtn" style="flex:1;" disabled>${localizedText(lang, 'Kabul Et ve Devam Et', 'Accept & Continue')}</button>
      `,
      onMount: (close, modalEl) => {
        const chk = modalEl.querySelector('#cgAcceptCheck');
        const acceptBtn = modalEl.querySelector('#cgAcceptBtn');
        chk?.addEventListener('change', () => {
          if (acceptBtn) acceptBtn.disabled = !chk.checked;
        });
        modalEl.querySelector('#cgCancelBtn')?.addEventListener('click', () => {
          done(false);
          close();
        });
        acceptBtn?.addEventListener('click', async () => {
          if (!chk?.checked) return;
          acceptBtn.disabled = true;
          try {
            await recordCommunityGuidelinesAcceptance();
            done(true);
            close();
          } catch (err) {
            acceptBtn.disabled = false;
            showToast?.(err?.message || localizedText(lang, 'Onay kaydedilemedi', 'Could not save consent'));
          }
        });
      }
    });
  });
}

export function openReportModal({
  openModal,
  showToast,
  lang = 'TR',
  targetType,
  targetId,
  targetOwnerUid,
  targetOwnerUsername = '',
  convId = '',
  snapshotText = '',
  onReported,
  onBlocked
} = {}) {
  if (typeof openModal !== 'function') return;
  let selectedReason = REPORT_REASONS[0].key;
  const ownerHandle = targetOwnerUsername ? `@${targetOwnerUsername.replace(/^@+/, '')}` : localizedText(lang, 'bu kullanıcı', 'this user');

  openModal({
    title: localizedText(lang, 'İçeriği Şikayet Et', 'Report Content'),
    bodyHtml: `
      <div id="repFormStage" style="display:flex; flex-direction:column; gap:10px;">
        <p class="muted-note" style="margin:0; font-size:12.5px; line-height:1.45;">
          ${localizedText(
            lang,
            'Şikayet sebebini seç. Bildirimin inceleme kuyruğuna iletilir ve bu içerik senin ekranından anında gizlenir.',
            'Select a reason. Your report will be submitted for review and this content will be hidden from your view immediately.'
          )}
        </p>
        <div id="repReasonsList" style="display:flex; flex-direction:column; gap:6px;">
          ${REPORT_REASONS.map((r, idx) => `
            <label class="card" style="padding:10px 12px; display:flex; align-items:center; gap:10px; cursor:pointer; background:${idx === 0 ? 'var(--accent-soft)' : 'var(--secondary)'}; border-color:${idx === 0 ? 'var(--accent)' : 'var(--border)'};" data-rep-card="${escHtml(r.key)}">
              <input type="radio" name="repReasonRadio" value="${escHtml(r.key)}" ${idx === 0 ? 'checked' : ''} style="accent-color:var(--accent);" />
              <span style="font-size:13px; font-weight:500;">${escHtml(localizedText(lang, r.tr, r.en))}</span>
            </label>
          `).join('')}
        </div>
        <div>
          <label class="muted-note" style="font-size:11.5px; display:block; margin-bottom:4px;">${localizedText(lang, 'Ek açıklama (isteğe bağlı, en fazla 240 karakter)', 'Additional details (optional, max 240 chars)')}</label>
          <textarea class="input-field" id="repDetailsInput" rows="3" maxlength="240" placeholder="${localizedText(lang, 'Kısaca ne olduğunu yazabilirsin...', 'Briefly describe what happened...')}" style="width:100%; resize:vertical;"></textarea>
        </div>
        <div id="repErrBox" class="muted-note hidden" style="color:var(--danger-vivid, #DC2626); font-size:12px;"></div>
      </div>
    `,
    footerHtml: `
      <button type="button" class="btn-secondary" id="repCancelBtn" style="flex:1;">${localizedText(lang, 'Vazgeç', 'Cancel')}</button>
      <button type="button" class="btn-danger-outline" id="repSubmitBtn" style="flex:1;">${svgIcon('flag', 15)} ${localizedText(lang, 'Şikayet Et', 'Submit Report')}</button>
    `,
    onMount: (close, modalEl) => {
      const errBox = modalEl.querySelector('#repErrBox');
      const submitBtn = modalEl.querySelector('#repSubmitBtn');
      const cancelBtn = modalEl.querySelector('#repCancelBtn');

      modalEl.querySelectorAll('input[name="repReasonRadio"]').forEach((radio) => {
        radio.addEventListener('change', () => {
          selectedReason = radio.value;
          modalEl.querySelectorAll('[data-rep-card]').forEach((card) => {
            const active = card.dataset.repCard === selectedReason;
            card.style.background = active ? 'var(--accent-soft)' : 'var(--secondary)';
            card.style.borderColor = active ? 'var(--accent)' : 'var(--border)';
          });
        });
      });

      cancelBtn?.addEventListener('click', close);

      submitBtn?.addEventListener('click', async () => {
        if (errBox) {
          errBox.classList.add('hidden');
          errBox.textContent = '';
        }
        submitBtn.disabled = true;
        try {
          const details = modalEl.querySelector('#repDetailsInput')?.value || '';
          await submitUgcReport({
            reporterProfile: loadLocalProfile(),
            targetType,
            targetId,
            targetOwnerUid,
            targetOwnerUsername,
            convId,
            reason: selectedReason,
            details,
            snapshotText,
            lang
          });
          onReported?.();

          // Switch modal into calm confirmation + one-tap Block User state
          const stage = modalEl.querySelector('#repFormStage');
          const footer = modalEl.querySelector('.modal-footer');
          if (stage) {
            stage.innerHTML = `
              <div class="card" style="background:var(--accent-soft); border-color:var(--accent); display:flex; flex-direction:column; gap:8px; text-align:center; align-items:center; padding:18px 14px;">
                <span style="color:var(--accent); display:inline-flex;">${svgIcon('checkCircle', 32)}</span>
                <strong style="font-size:15px;">${localizedText(lang, 'Şikayetin İletildi', 'Report Submitted')}</strong>
                <p class="muted-note" style="margin:0; font-size:12.5px; line-height:1.45; color:var(--ink);">
                  ${localizedText(
                    lang,
                    'Topluluğumuzu güvende tutmaya yardım ettiğin için teşekkürler. Bu içerik ekranından gizlendi.',
                    'Thank you for helping keep our community safe. This content has been hidden from your view.'
                  )}
                </p>
              </div>
              <button type="button" class="btn-danger-outline" id="repQuickBlockBtn" style="width:100%;">
                ${svgIcon('block', 16)} ${localizedText(lang, `Bu Kullanıcıyı Engelle (${ownerHandle})`, `Block This User (${ownerHandle})`)}
              </button>
            `;
            stage.querySelector('#repQuickBlockBtn')?.addEventListener('click', async (e) => {
              const bBtn = e.currentTarget;
              bBtn.disabled = true;
              try {
                await blockUser(targetOwnerUid);
                showToast?.(localizedText(lang, 'Kullanıcı engellendi', 'User blocked'));
                onBlocked?.(targetOwnerUid);
                close();
              } catch (blockErr) {
                bBtn.disabled = false;
                showToast?.(blockErr?.message || localizedText(lang, 'Engellenemedi', 'Could not block user'));
              }
            });
          }
          if (footer) {
            footer.innerHTML = `<button type="button" class="btn-primary" id="repDoneBtn" style="width:100%;">${localizedText(lang, 'Tamam', 'Done')}</button>`;
            footer.querySelector('#repDoneBtn')?.addEventListener('click', close);
          }
        } catch (err) {
          submitBtn.disabled = false;
          if (errBox) {
            errBox.textContent = err?.message || localizedText(lang, 'Şikayet gönderilemedi', 'Could not submit report');
            errBox.classList.remove('hidden');
          } else {
            showToast?.(err?.message || 'Hata');
          }
        }
      });
    }
  });
}

export async function openDeleteAccountModal({ openModal, showToast, lang = 'TR', onDeleted } = {}) {
  if (typeof openModal !== 'function') return;
  const authState = getAuthAccountState();
  const profile = loadLocalProfile();
  let hasPasswordProvider = Boolean(authState.isEmailLinked);
  try {
    const auth = await ensureFirebaseAuth();
    if (auth?.idToken) {
      const providers = await lookupCurrentAccountProviders(auth.idToken);
      hasPasswordProvider = providers.includes('password');
    }
  } catch {
    // fallback to authState
  }

  let step = 1;

  openModal({
    title: localizedText(lang, 'Hesabımı Kalıcı Olarak Sil', 'Permanently Delete Account'),
    bodyHtml: `<div id="delAccBody" style="display:flex; flex-direction:column; gap:10px;"></div>`,
    footerHtml: `<div id="delAccFooter" style="display:flex; gap:8px; width:100%;"></div>`,
    onMount: (close, modalEl) => {
      const bodyEl = modalEl.querySelector('#delAccBody');
      const footerEl = modalEl.querySelector('#delAccFooter');

      const renderStep = () => {
        if (step === 1) {
          bodyEl.innerHTML = `
            <div class="card" style="background:rgba(220,38,38,0.10); border-color:rgba(220,38,38,0.45); display:flex; flex-direction:column; gap:6px;">
              <strong style="font-size:13.5px; color:var(--danger-vivid, #DC2626); display:flex; align-items:center; gap:6px;">
                ${svgIcon('warning', 18)} ${localizedText(lang, 'Bu İşlem Geri Alınamaz', 'This Action Cannot Be Undone')}
              </strong>
              <p style="margin:0; font-size:12.5px; line-height:1.45; color:var(--ink);">
                ${localizedText(
                  lang,
                  `Sosyal hesabın ${profile?.username ? `(@${escHtml(profile.username)})` : ''} kalıcı olarak silinecektir:`,
                  `Your social account ${profile?.username ? `(@${escHtml(profile.username)})` : ''} will be permanently deleted:`
                )}
              </p>
              <ul style="margin:4px 0 0 18px; padding:0; font-size:12px; line-height:1.45; color:var(--ink);">
                <li>${localizedText(lang, 'Kullanıcı adın, profilin, vitrinin ve biyografin', 'Your username, profile, showcase, and bio')}</li>
                <li>${localizedText(lang, 'Tüm sosyal gönderilerin, yorumların, takiplerin ve bildirimlerin', 'All your social posts, comments, follows, and notifications')}</li>
                <li>${localizedText(lang, 'Firebase kimlik doğrulama hesabın', 'Your Firebase authentication account')}</li>
              </ul>
              <p class="muted-note" style="margin:4px 0 0; font-size:11.5px;">
                ${localizedText(lang, 'Not: Yalnızca bu cihazda yerel saklanan dolap kıyafetlerin ve kombinlerin korunur.', 'Note: Local wardrobe items and outfits stored only on this device remain untouched.')}
              </p>
            </div>
          `;
          footerEl.innerHTML = `
            <button type="button" class="btn-secondary" id="delAccCancel1" style="flex:1;">${localizedText(lang, 'Vazgeç', 'Cancel')}</button>
            <button type="button" class="btn-danger-outline" id="delAccNext1" style="flex:1;">${localizedText(lang, 'Devam Et', 'Continue')}</button>
          `;
          footerEl.querySelector('#delAccCancel1')?.addEventListener('click', close);
          footerEl.querySelector('#delAccNext1')?.addEventListener('click', () => {
            step = 2;
            renderStep();
          });
          return;
        }

        bodyEl.innerHTML = `
          <p class="muted-note" style="margin:0; font-size:12.5px; line-height:1.45;">
            ${hasPasswordProvider && authState.email
              ? localizedText(
                  lang,
                  `Son onay için ${escHtml(authState.email)} hesabının mevcut şifresini gir:`,
                  `Enter the current password for ${escHtml(authState.email)} to confirm permanent deletion:`
                )
              : localizedText(
                  lang,
                  'Son onay için aşağıdaki kutuya büyük harflerle SİL yaz:',
                  'Type DELETE in the box below to confirm permanent deletion:'
                )}
          </p>
          ${hasPasswordProvider && authState.email
            ? `<input type="password" class="input-field" id="delAccPassword" autocomplete="current-password" placeholder="${localizedText(lang, 'Mevcut şifren', 'Current password')}" />`
            : `<input type="text" class="input-field" id="delAccConfirmText" autocomplete="off" spellcheck="false" placeholder="${localizedText(lang, 'SİL', 'DELETE')}" />`}
          <div id="delAccErr" class="muted-note hidden" style="color:var(--danger-vivid, #DC2626); font-size:12px;"></div>
        `;
        footerEl.innerHTML = `
          <button type="button" class="btn-secondary" id="delAccBack2" style="flex:1;">${localizedText(lang, 'Geri', 'Back')}</button>
          <button type="button" class="btn-danger-outline" id="delAccConfirmBtn" style="flex:1;">${svgIcon('deleteOutline', 15)} ${localizedText(lang, 'Hesabı Kalıcı Sil', 'Delete Permanently')}</button>
        `;
        footerEl.querySelector('#delAccBack2')?.addEventListener('click', () => {
          step = 1;
          renderStep();
        });
        const confirmBtn = footerEl.querySelector('#delAccConfirmBtn');
        const errEl = bodyEl.querySelector('#delAccErr');
        confirmBtn?.addEventListener('click', async () => {
          if (errEl) {
            errEl.classList.add('hidden');
            errEl.textContent = '';
          }
          confirmBtn.disabled = true;
          try {
            const password = bodyEl.querySelector('#delAccPassword')?.value || '';
            const confirmationText = bodyEl.querySelector('#delAccConfirmText')?.value || '';
            await deleteCurrentAccountPermanently({ password, confirmationText, lang });
            showToast?.(localizedText(lang, 'Hesabın kalıcı olarak silindi.', 'Your account has been permanently deleted.'));
            close();
            onDeleted?.();
          } catch (err) {
            confirmBtn.disabled = false;
            if (errEl) {
              errEl.textContent = err?.message || localizedText(lang, 'Hesap silinemedi.', 'Could not delete account.');
              errEl.classList.remove('hidden');
            }
          }
        });
      };

      renderStep();
    }
  });
}

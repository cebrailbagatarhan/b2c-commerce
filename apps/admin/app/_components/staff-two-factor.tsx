"use client";

import { brand } from "@29harf/ui/brand";
import bwipjs from "bwip-js/browser";
import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from "react";
import {
  adminGet, adminMutation,
  type StaffRecoveryCodes, type StaffTwoFactorEnrolment, type StaffTwoFactorStatus,
} from "../../lib/admin-client";
import { groupSecret, qrOptions } from "../../lib/two-factor-qr";
import { date } from "./admin-format";
import "../security.css";

/** The otpauth URI is rendered into a QR code in the browser; the secret never goes to another service. */
function QrImage({ value }: { value: string }) {
  const src = useMemo(() => {
    try {
      // eclevel is a symbology option the generic type does not list.
      const options = qrOptions(value) as Parameters<typeof bwipjs.toSVG>[0];
      const svg = bwipjs.toSVG(options);
      return `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`;
    } catch { return ""; }
  }, [value]);
  if (!src) return <p role="alert">QR kodu oluşturulamadı. Aşağıdaki anahtarı uygulamaya elle girin.</p>;
  // eslint-disable-next-line @next/next/no-img-element
  return <img className="tfa-qr" src={src} width={208} height={208} alt="İki adımlı doğrulama için QR kodu. Okutamıyorsanız altındaki kurulum anahtarını kullanın." />;
}

const errorText = (error: unknown, fallback: string) => (error instanceof Error ? error.message : fallback);

type Phase = "overview" | "scan" | "codes";

export function StaffTwoFactorPanel({ forced = false, onChanged }: { forced?: boolean; onChanged?: () => void }) {
  const [status, setStatus] = useState<StaffTwoFactorStatus | null>(null);
  const [loadError, setLoadError] = useState("");
  const [phase, setPhase] = useState<Phase>("overview");
  const [enrolment, setEnrolment] = useState<StaffTwoFactorEnrolment | null>(null);
  const [codes, setCodes] = useState<string[]>([]);
  const [saved, setSaved] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [password, setPassword] = useState("");
  const [code, setCode] = useState("");
  const [manage, setManage] = useState<"" | "regenerate" | "disable">("");
  const codeInput = useRef<HTMLInputElement>(null);
  const codesHeading = useRef<HTMLHeadingElement>(null);

  const load = useCallback(async () => {
    try {
      setStatus(await adminGet<StaffTwoFactorStatus>("auth/2fa"));
      setLoadError("");
    } catch (reason) {
      setLoadError(errorText(reason, "Durum yüklenemedi."));
    }
  }, []);
  useEffect(() => { void load(); }, [load]);
  useEffect(() => { if (phase === "scan") codeInput.current?.focus(); }, [phase]);
  useEffect(() => { if (phase === "codes") codesHeading.current?.focus(); }, [phase]);

  function reset() { setPassword(""); setCode(""); setError(""); }

  async function run(action: () => Promise<void>, fallback: string) {
    setBusy(true);
    setError("");
    try { await action(); } catch (reason) { setError(errorText(reason, fallback)); } finally { setBusy(false); }
  }

  function start(event: FormEvent) {
    event.preventDefault();
    void run(async () => {
      setEnrolment(await adminMutation<StaffTwoFactorEnrolment>("auth/2fa/enroll/start", { password }));
      setPassword("");
      setCode("");
      setNotice("");
      setPhase("scan");
    }, "Kurulum başlatılamadı.");
  }

  function confirm(event: FormEvent) {
    event.preventDefault();
    void run(async () => {
      const result = await adminMutation<StaffRecoveryCodes>("auth/2fa/enroll/confirm", { code });
      setCodes(result.recoveryCodes);
      setEnrolment(null);
      setCode("");
      setSaved(false);
      setPhase("codes");
      await load();
    }, "Kod doğrulanamadı.");
  }

  function regenerate(event: FormEvent) {
    event.preventDefault();
    void run(async () => {
      const result = await adminMutation<StaffRecoveryCodes>("auth/2fa/recovery-codes", { password, code });
      setCodes(result.recoveryCodes);
      reset();
      setManage("");
      setSaved(false);
      setPhase("codes");
      await load();
    }, "Kurtarma kodları yenilenemedi.");
  }

  function disable(event: FormEvent) {
    event.preventDefault();
    void run(async () => {
      await adminMutation<void>("auth/2fa/disable", { password, code });
      reset();
      setManage("");
      setNotice("İki adımlı doğrulama kapatıldı. Diğer cihazlardaki oturumlarınız sonlandırıldı.");
      await load();
      onChanged?.();
    }, "İki adımlı doğrulama kapatılamadı.");
  }

  function finish() {
    setCodes([]);
    setPhase("overview");
    setNotice("İki adımlı doğrulama açık. Diğer cihazlardaki oturumlarınız sonlandırıldı.");
    onChanged?.();
  }

  const copy = () => void navigator.clipboard?.writeText(codes.join("\n")).then(
    () => setNotice("Kurtarma kodları panoya kopyalandı."),
    () => setError("Kopyalanamadı; kodları elle seçin."),
  );
  function download() {
    const blob = new Blob([`${brand.name} yönetim paneli - kurtarma kodları\nHer kod bir kez kullanılabilir.\n\n${codes.join("\n")}\n`], { type: "text/plain" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = "29harf-kurtarma-kodlari.txt";
    link.click();
    URL.revokeObjectURL(url);
  }

  if (loadError && !status) {
    return <div className="tfa"><p className="admin-alert" role="alert">{loadError}</p><button type="button" className="table-action" onClick={() => void load()}>Yeniden dene</button></div>;
  }
  if (!status) return <div className="tfa" role="status">Durum yükleniyor…</div>;

  return (
    <div className="tfa">
      {error && <p className="admin-alert" role="alert">{error}</p>}
      {notice && <p className="admin-alert tfa-notice" role="status">{notice}</p>}

      {!status.available && (
        <p className="admin-alert" role="alert">
          İki adımlı doğrulama bu ortamda yapılandırılmamış (şifreleme anahtarı yok). Sistem yöneticisine başvurun.
        </p>
      )}

      {phase === "codes" && (
        <section aria-labelledby="tfa-codes-title" className="tfa-block">
          <h2 id="tfa-codes-title" tabIndex={-1} ref={codesHeading}>Kurtarma kodlarınız</h2>
          <p>Cihazınıza erişemediğinizde her kod yalnızca <strong>bir kez</strong> giriş yapmanızı sağlar. Bu kodlar <strong>yalnızca şimdi</strong> gösterilir; güvenli bir yere kaydedin.</p>
          <ul className="tfa-codes" aria-label="Kurtarma kodları">
            {codes.map((item) => <li key={item}><code>{item}</code></li>)}
          </ul>
          <div className="tfa-actions">
            <button type="button" className="table-action table-action--wrap" onClick={copy}>Panoya kopyala</button>
            <button type="button" className="table-action table-action--wrap" onClick={download}>Metin dosyası olarak indir</button>
          </div>
          <label className="tfa-check">
            <input type="checkbox" checked={saved} onChange={(event) => setSaved(event.target.checked)} />
            <span>Kurtarma kodlarını güvenli bir yere kaydettim.</span>
          </label>
          <button type="button" className="primary-action" disabled={!saved} onClick={finish}>Tamam</button>
        </section>
      )}

      {phase === "scan" && enrolment && (
        <section aria-labelledby="tfa-scan-title" className="tfa-block">
          <h2 id="tfa-scan-title">Doğrulama uygulamasını bağlayın</h2>
          <ol className="tfa-steps">
            <li>Telefonunuzda bir doğrulama uygulaması (Google Authenticator, Microsoft Authenticator, 1Password vb.) açın.</li>
            <li>QR kodunu okutun. Okutamıyorsanız aşağıdaki anahtarı elle girin (zaman tabanlı, 6 haneli).</li>
            <li>Uygulamanın gösterdiği 6 haneli kodu girerek kurulumu onaylayın.</li>
          </ol>
          <QrImage value={enrolment.otpauthUri} />
          <p className="tfa-secret"><span>Kurulum anahtarı</span> <code>{groupSecret(enrolment.secret)}</code></p>
          <form onSubmit={confirm}>
            <label>
              <span>Uygulamadaki 6 haneli kod</span>
              <input ref={codeInput} value={code} onChange={(event) => setCode(event.target.value)} inputMode="numeric" autoComplete="one-time-code" pattern="[0-9 ]*" maxLength={7} required />
            </label>
            <div className="tfa-actions">
              <button className="primary-action" type="submit" disabled={busy || code.replace(/\s/g, "").length !== 6}>{busy ? "Doğrulanıyor…" : "Doğrula ve etkinleştir"}</button>
              <button type="button" className="table-action table-action--wrap" disabled={busy} onClick={() => { setEnrolment(null); setPhase("overview"); reset(); }}>Vazgeç</button>
            </div>
          </form>
        </section>
      )}

      {phase === "overview" && !status.enabled && (
        <section aria-labelledby="tfa-off-title" className="tfa-block">
          <h2 id="tfa-off-title">İki adımlı doğrulama kapalı</h2>
          <p>
            {forced || status.required
              ? "Rolünüz için iki adımlı doğrulama zorunludur. Devam etmek için şimdi kurun."
              : "Hesabınıza parolanın yanında telefonunuzdaki 6 haneli kodla giriş yapın. Parolanız çalınsa bile hesabınız korunur."}
          </p>
          <form onSubmit={start}>
            <label>
              <span>Mevcut parolanız</span>
              <input type="password" value={password} onChange={(event) => setPassword(event.target.value)} autoComplete="current-password" maxLength={128} required />
            </label>
            <button className="primary-action" type="submit" disabled={busy || !status.available}>{busy ? "Hazırlanıyor…" : "Kurulumu başlat"}</button>
          </form>
        </section>
      )}

      {phase === "overview" && status.enabled && (
        <section aria-labelledby="tfa-on-title" className="tfa-block">
          <h2 id="tfa-on-title">İki adımlı doğrulama açık</h2>
          <p>
            {status.enabledAt ? `${date(status.enabledAt)} tarihinden beri açık. ` : ""}
            Kalan kurtarma kodu: <strong>{status.recoveryCodesRemaining}</strong>
            {status.recoveryCodesRemaining <= 3 ? " — azaldı, yenilemeniz önerilir." : "."}
          </p>
          {manage === "" && (
            <div className="tfa-actions">
              <button type="button" className="table-action table-action--wrap" onClick={() => { reset(); setManage("regenerate"); }}>Kurtarma kodlarını yenile</button>
              {!status.required && (
                <button type="button" className="table-action table-action--wrap" onClick={() => { reset(); setManage("disable"); }}>İki adımlı doğrulamayı kapat</button>
              )}
            </div>
          )}
          {status.required && manage === "" && <small>Rolünüz için zorunlu olduğundan kapatılamaz. Cihazınızı kaybederseniz bir yöneticiden sıfırlama isteyin.</small>}
          {manage !== "" && (
            <form onSubmit={manage === "regenerate" ? regenerate : disable} aria-label={manage === "regenerate" ? "Kurtarma kodlarını yenile" : "İki adımlı doğrulamayı kapat"}>
              <p>{manage === "regenerate" ? "Eski kodlar geçersiz olur. İşlem için parolanızı ve uygulamadaki güncel kodu girin." : "Parolanızı ve uygulamadaki güncel kodu (ya da bir kurtarma kodunu) girin. Diğer oturumlarınız kapatılır."}</p>
              <label>
                <span>Mevcut parolanız</span>
                <input type="password" value={password} onChange={(event) => setPassword(event.target.value)} autoComplete="current-password" maxLength={128} required />
              </label>
              <label>
                <span>{manage === "regenerate" ? "Uygulamadaki 6 haneli kod" : "6 haneli kod veya kurtarma kodu"}</span>
                <input value={code} onChange={(event) => setCode(event.target.value)} autoComplete="one-time-code" maxLength={16} required />
              </label>
              <div className="tfa-actions">
                <button className="primary-action" type="submit" disabled={busy}>{busy ? "İşleniyor…" : manage === "regenerate" ? "Yeni kodlar üret" : "Kapat"}</button>
                <button type="button" className="table-action table-action--wrap" disabled={busy} onClick={() => { setManage(""); reset(); }}>Vazgeç</button>
              </div>
            </form>
          )}
        </section>
      )}
    </div>
  );
}

export function SecurityScreen() {
  return (
    <section className="admin-section">
      <div className="admin-section-heading">
        <div><span>Hesap</span><h1>Hesap güvenliği</h1></div>
      </div>
      <StaffTwoFactorPanel />
    </section>
  );
}

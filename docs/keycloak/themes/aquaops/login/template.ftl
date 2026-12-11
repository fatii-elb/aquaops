<#ftl output_format="HTML" auto_esc=true>
<#macro registrationLayout bodyClass="" displayInfo=false displayMessage=true displayRequiredFields=false>
<!doctype html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex,nofollow"><title>AquaOps — Authentification</title>
<link rel="stylesheet" href="${url.resourcesPath}/css/aquaops.css">
<script type="importmap">{"imports":{"rfc4648":"${url.resourcesCommonPath}/vendor/rfc4648/rfc4648.js"}}</script>
<script type="module" src="${url.resourcesPath}/js/aquaops.js"></script>
<#if scripts??><#list scripts as script><script src="${script}" type="text/javascript"></script></#list></#if>
<script type="module">
<#outputformat "JavaScript">
import { startSessionPolling, checkAuthSession } from ${(url.resourcesPath + "/js/authChecker.js")?c};
startSessionPolling(${url.ssoLoginInOtherTabsUrl?c});
<#if authenticationSession??>checkAuthSession(${authenticationSession.authSessionIdHash?c});</#if>
</#outputformat>
</script>
</head><body>
<div class="min-h-screen flex flex-col justify-between overflow-x-hidden relative bg-slate-50 text-slate-800 antialiased font-sans">

  <div class="glow-sphere w-[550px] h-[550px] -top-32 -left-20 bg-sky-200/50"></div>
  <div class="glow-sphere w-[500px] h-[500px] top-1/2 -right-32 bg-cyan-100/60"></div>
  <div class="glow-sphere w-[400px] h-[400px] -bottom-24 left-1/3 bg-blue-100/50"></div>

  <!-- Barre du haut -->
  <header class="w-full relative z-20 border-b border-slate-200/80 bg-white/70 backdrop-blur-md px-6 py-3.5">
    <div class="max-w-7xl mx-auto flex items-center justify-between">
      <div class="flex items-center gap-3">
        <div class="w-10 h-10 rounded-xl bg-linear-to-tr from-sky-600 via-sky-500 to-cyan-400 flex items-center justify-center shadow-md shadow-sky-500/20 text-white">
          <svg class="w-6 h-6" fill="currentColor" viewBox="0 0 24 24">
            <path d="M12 2.69l5.66 5.66a8 8 0 1 1-11.31 0z"></path>
          </svg>
        </div>
        <div>
          <div class="flex items-center gap-1.5">
            <span class="text-xl font-bold tracking-tight text-slate-900">Aqua<span class="text-sky-600">Ops</span></span>
            <span class="px-1.5 py-0.5 rounded text-[10px] font-semibold tracking-wide bg-sky-100 text-sky-700">v1.1.0</span>
          </div>
          <p class="text-[11px] font-medium tracking-wide text-slate-400">Surveiller • Détecter • Protéger</p>
        </div>
      </div>
      <div class="hidden sm:flex items-center gap-2 bg-sky-50 text-sky-700 border border-sky-200 px-3 py-1.5 rounded-full text-xs font-medium">Portail d’authentification</div>
    </div>
  </header>

  <!-- Contenu principal -->
  <main class="flex-1 flex items-center justify-center p-4 sm:p-6 lg:p-8 relative z-10 telemetry-grid">
    <div class="max-w-6xl w-full grid grid-cols-1 lg:grid-cols-12 gap-8 lg:gap-12 items-center">

      <!-- Colonne gauche : présentation -->
      <section class="hidden lg:flex lg:col-span-6 flex-col justify-between space-y-8 pr-4">
        <div class="space-y-4">
          <div class="inline-flex items-center gap-2 px-3 py-1 rounded-full bg-sky-100/90 border border-sky-200 text-sky-800 text-xs font-semibold">
            <svg class="w-4 h-4 text-sky-600" fill="currentColor" viewBox="0 0 20 20">
              <path clip-rule="evenodd" d="M10 18a8 8 0 100-16 8 8 0 000 16zm1-12a1 1 0 10-2 0v4a1 1 0 00.293.707l2.828 2.829a1 1 0 101.415-1.415L11 9.586V6z" fill-rule="evenodd"></path>
            </svg>
            Plateforme IoT &amp; Télémétrie en temps réel
          </div>
          <h1 class="text-3xl xl:text-4xl font-extrabold text-slate-900 leading-tight">
            Supervisez le réseau d’eau avec une précision millimétrique.
          </h1>
          <p class="text-slate-600 text-sm leading-relaxed max-w-lg">
            Plateforme unifiée pour ingénieurs d'exploitation, régulateurs de pression et techniciens de distribution municipale.
          </p>
        </div>

        <div class="relative bg-white/80 backdrop-blur-md rounded-2xl p-5 border border-slate-200/90 shadow-xl shadow-sky-500/5 overflow-hidden">
          <div class="flex items-center justify-between pb-3 border-b border-slate-100">
            <div class="flex items-center gap-2.5">
              <span class="w-2.5 h-2.5 rounded-full bg-emerald-500"></span>
              <span class="text-xs font-bold text-slate-800 uppercase tracking-wide">Flux Réseau Hydraulique — illustration</span>
            </div>
            <span class="text-[11px] font-mono text-sky-600 font-semibold bg-sky-50 px-2 py-0.5 rounded border border-sky-100">
              Exemple de supervision
            </span>
          </div>

          <div class="relative h-44 my-3 rounded-xl bg-linear-to-b from-sky-50/60 to-slate-50 border border-slate-200/60 p-3 overflow-hidden flex items-center justify-center">
            <svg class="w-full h-full text-sky-300" fill="none" stroke="currentColor" viewBox="0 0 380 140">
              <path class="opacity-80" d="M 40 70 Q 110 30, 180 70 T 320 60" fill="none" stroke="#38bdf8" stroke-dasharray="6 4" stroke-linecap="round" stroke-width="3"></path>
              <path d="M 180 70 L 240 120 L 330 110" fill="none" stroke="#0ea5e9" stroke-linecap="round" stroke-width="2.5"></path>
              <path d="M 80 110 L 180 70" fill="none" stroke="#93c5fd" stroke-linecap="round" stroke-width="2"></path>
              <circle cx="40" cy="70" fill="#0284c7" r="7" stroke="#ffffff" stroke-width="2"></circle>
              <circle cx="180" cy="70" fill="#0ea5e9" r="10" stroke="#ffffff" stroke-width="3"></circle>
              <circle cx="320" cy="60" fill="#0284c7" r="8" stroke="#ffffff" stroke-width="2"></circle>
              <circle cx="240" cy="120" fill="#38bdf8" r="6" stroke="#ffffff" stroke-width="2"></circle>
              <circle cx="80" cy="110" fill="#38bdf8" r="5" stroke="#ffffff" stroke-width="2"></circle>
              <circle cx="330" cy="110" fill="#10b981" r="6" stroke="#ffffff" stroke-width="2"></circle>
            </svg>

            <div class="absolute top-4 right-10 bg-white/95 shadow-md border border-slate-200/90 px-3 py-1.5 rounded-lg flex items-center gap-2 text-xs">
              <span class="relative flex h-2 w-2">
                <span class="ping-ring absolute inline-flex h-full w-full rounded-full bg-sky-400 opacity-75"></span>
                <span class="relative inline-flex rounded-full h-2 w-2 bg-sky-500"></span>
              </span>
              <div>
                <p class="font-bold text-slate-800 text-[11px]">Station Pompage P2</p>
                <p class="text-[10px] text-slate-500 font-mono">Pression: 4.8 bar • OK</p>
              </div>
            </div>

            <div class="absolute bottom-3 left-6 bg-white/95 shadow-md border border-amber-200 px-3 py-1.5 rounded-lg flex items-center gap-2 text-xs">
              <div class="w-2 h-2 rounded-full bg-amber-500"></div>
              <div>
                <p class="font-bold text-amber-900 text-[11px]">Capteur S07 (Vigilance)</p>
                <p class="text-[10px] text-slate-500 font-mono">Niveau: Débit stable</p>
              </div>
            </div>
          </div>

          <div class="grid grid-cols-3 gap-3 pt-2 text-center">
            <div class="bg-slate-50/80 border border-slate-100 rounded-xl p-2.5">
              <span class="text-[10px] uppercase font-bold text-slate-400">Débit Total</span>
              <p class="text-sm font-bold text-slate-800 font-mono mt-0.5">2 480 <span class="text-[10px] font-sans font-normal text-slate-500">m³/h</span></p>
              <span class="text-[10px] text-emerald-600 font-medium">↑ +2.5%</span>
            </div>
            <div class="bg-slate-50/80 border border-slate-100 rounded-xl p-2.5">
              <span class="text-[10px] uppercase font-bold text-slate-400">Pression Moy.</span>
              <p class="text-sm font-bold text-slate-800 font-mono mt-0.5">4.2 <span class="text-[10px] font-sans font-normal text-slate-500">bar</span></p>
              <span class="text-[10px] text-emerald-600 font-medium">↑ +1.2%</span>
            </div>
            <div class="bg-slate-50/80 border border-slate-100 rounded-xl p-2.5">
              <span class="text-[10px] uppercase font-bold text-slate-400">Qualité Eau</span>
              <p class="text-sm font-semibold text-sky-700 mt-0.5">Excellente</p>
              <span class="text-[10px] text-slate-400 font-mono">pH 7.2</span>
            </div>
          </div>
        </div>

        <div class="flex items-center gap-6 text-xs text-slate-500 pt-2">
          <div class="flex items-center gap-2">
            <div class="p-1 rounded bg-emerald-100 text-emerald-700">
              <svg class="w-3.5 h-3.5" fill="none" stroke="currentColor" stroke-width="2.5" viewBox="0 0 24 24">
                <path d="M9 12l2 2 4-4m5.618-4.016A11.955 11.955 0 0112 2.944a11.955 11.955 0 01-8.618 3.04A12.02 12.02 0 003 9c0 5.591 3.824 10.29 9 11.622 5.176-1.332 9-6.03 9-11.622 0-1.042-.133-2.052-.382-3.016z" stroke-linecap="round" stroke-linejoin="round"></path>
              </svg>
            </div>
            <span>Accès contrôlé</span>
          </div>
          <div class="flex items-center gap-2">
            <div class="p-1 rounded bg-sky-100 text-sky-700">
              <svg class="w-3.5 h-3.5" fill="none" stroke="currentColor" stroke-width="2.5" viewBox="0 0 24 24">
                <path d="M15 7a2 2 0 012 2m4 0a6 6 0 01-7.743 5.743L11 17H9v2H7v2H4a1 1 0 01-1-1v-2.586a1 1 0 01.293-.707l5.964-5.964A6 6 0 1121 9z" stroke-linecap="round" stroke-linejoin="round"></path>
              </svg>
            </div>
            <span>SSO Keycloak IAM</span>
          </div>
          <div class="flex items-center gap-2">
            <div class="p-1 rounded bg-slate-200 text-slate-700">
              <svg class="w-3.5 h-3.5" fill="none" stroke="currentColor" stroke-width="2.5" viewBox="0 0 24 24">
                <path d="M13 10V3L4 14h7v7l9-11h-7z" stroke-linecap="round" stroke-linejoin="round"></path>
              </svg>
            </div>
            <span>Télémétrie</span>
          </div>
        </div>
      </section>

      <!-- Colonne droite : formulaire -->
      <section class="lg:col-span-6 w-full max-w-md mx-auto">
        <div class="bg-white/90 backdrop-blur-xl rounded-3xl p-8 sm:p-9 shadow-2xl shadow-sky-950/10 border border-slate-200/90 relative">

          <div class="text-left mb-7">
            <div class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md bg-slate-100 text-slate-700 text-xs font-medium mb-3">
              <svg class="w-3.5 h-3.5 text-sky-600" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24">
                <path d="M12 15v2m-6 4h12a2 2 0 002-2v-6a2 2 0 00-2-2H6a2 2 0 00-2 2v6a2 2 0 002 2zm10-10V7a4 4 0 00-8 0v4h8z" stroke-linecap="round" stroke-linejoin="round"></path>
              </svg>
              Portail Opérateur &amp; Supervision
            </div>
            <h2 id="kc-page-title" class="text-2xl font-bold tracking-tight text-slate-900"><#nested "header"></h2>
            <p class="text-xs sm:text-sm text-slate-500 mt-1">
              Accès sécurisé à votre espace de travail
            </p>
          </div>

<#if auth?has_content && auth.showUsername() && !auth.showResetCredentials()>
<p class="text-sm text-slate-600 mb-3">${auth.attemptedUsername!} · <a href="${url.loginRestartFlowUrl}">Changer de compte</a></p>
</#if>
<#if displayMessage && message?has_content && (message.type != 'warning' || !isAppInitiatedAction??)>
<div class="aqua-message <#if message.type == 'error'>aqua-error</#if>" role="alert">${kcSanitize(message.summary)?no_esc}</div>
</#if>
<div id="kc-content"><div id="kc-content-wrapper"><#nested "form"></div></div>
<#if auth?has_content && auth.showTryAnotherWayLink()>
<form action="${url.loginAction}" method="post"><input type="hidden" name="tryAnotherWay" value="on"><button type="submit" class="aqua-secondary">${msg("doTryAnotherWay")}</button></form>
</#if>
<#nested "socialProviders">
<#if displayInfo><div id="kc-info"><#nested "info"></div></#if>
          <div class="mt-6 pt-4 border-t border-slate-100 flex items-center justify-between text-[11px] text-slate-400">
            <div class="flex items-center gap-1.5">
              <svg class="w-3.5 h-3.5 text-emerald-600" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24">
                <path d="M9 12l2 2 4-4m5.618-4.016A11.955 11.955 0 0112 2.944a11.955 11.955 0 01-8.618 3.04A12.02 12.02 0 003 9c0 5.591 3.824 10.29 9 11.622 5.176-1.332 9-6.03 9-11.622 0-1.042-.133-2.052-.382-3.016z" stroke-linecap="round" stroke-linejoin="round"></path>
              </svg>
              <span>Authentification gérée par Keycloak</span>
            </div>

          </div>
        </div>

        <p class="text-center text-xs text-slate-500 mt-4">Besoin d’accès ? Contactez votre administrateur.</p>
      </section>
    </div>
  </main>

  <footer class="w-full relative z-20 border-t border-slate-200/80 bg-white/60 backdrop-blur-md px-6 py-3.5 text-xs text-slate-500 text-center">© 2026 AquaOps Systems Inc. · Portail sécurisé</footer>
</div>
</body></html>
</#macro>

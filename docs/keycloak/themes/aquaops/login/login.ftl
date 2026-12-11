<#ftl output_format="HTML" auto_esc=true>
<#import "template.ftl" as layout>
<@layout.registrationLayout displayMessage=!messagesPerField.existsError('username','password'); section>
<#if section == "header">Connexion AquaOps<#elseif section == "form">
<#if realm.password>
          <form class="space-y-4" id="kc-form-login" action="${url.loginAction}" method="post">

            <#if !usernameHidden??>
            <div>
              <label class="block text-xs font-semibold text-slate-700 mb-1.5" for="username">
                Identifiant ou adresse e-mail professionnelle
              </label>
              <div class="relative rounded-xl shadow-sm">
                <div class="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-slate-400">
                  <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24">
                    <path d="M16 12a4 4 0 10-8 0 4 4 0 008 0zm0 0v1.5a2.5 2.5 0 005 0V12a9 9 0 10-9 9m4.5-1.206a8.959 8.959 0 01-4.5 1.207" stroke-linecap="round" stroke-linejoin="round"></path>
                  </svg>
                </div>
                <input id="username" name="username" type="text" autocomplete="username" required
                  value="${(login.username!'')}" autofocus aria-invalid="${messagesPerField.existsError('username','password')?c}"
                  placeholder="prenom.nom"
                  class="block w-full pl-10 pr-3.5 py-2.5 text-sm rounded-xl border border-slate-200 bg-white placeholder-slate-400 text-slate-900 focus:outline-none focus:ring-2 focus:ring-sky-500 focus:border-sky-500 transition duration-150" />
              </div>
            </div>

            </#if>
            <div>
              <div class="flex items-center justify-between mb-1.5">
                <label class="block text-xs font-semibold text-slate-700" for="password">
                  Mot de passe de sécurité
                </label>
                <#if realm.resetPasswordAllowed><a class="text-xs font-medium text-sky-600 hover:text-sky-700 hover:underline" href="${url.loginResetCredentialsUrl}">
                  Mot de passe oublié ?
                </a></#if>
              </div>
              <div class="relative rounded-xl shadow-sm">
                <div class="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-slate-400">
                  <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24">
                    <path d="M12 15v2m-6 4h12a2 2 0 002-2v-6a2 2 0 00-2-2H6a2 2 0 00-2 2v6a2 2 0 002 2zm10-10V7a4 4 0 00-8 0v4h8z" stroke-linecap="round" stroke-linejoin="round"></path>
                  </svg>
                </div>
                <input id="password" name="password" autocomplete="current-password" required
                  type="password" aria-invalid="${messagesPerField.existsError('username','password')?c}"
                  placeholder="••••••••••••"
                  class="block w-full pl-10 pr-10 py-2.5 text-sm rounded-xl border border-slate-200 bg-white placeholder-slate-400 text-slate-900 focus:outline-none focus:ring-2 focus:ring-sky-500 focus:border-sky-500 transition duration-150" />
                <button type="button" id="aqua-password-toggle" aria-controls="password" aria-pressed="false" aria-label="Afficher/masquer le mot de passe"
                  class="absolute inset-y-0 right-0 pr-3 flex items-center text-slate-400 hover:text-slate-600 focus:outline-none">
                  <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24">
                    <path d="M15 12a3 3 0 11-6 0 3 3 0 016 0z" stroke-linecap="round" stroke-linejoin="round"></path>
                    <path d="M2.458 12C3.732 7.943 7.523 5 12 5c4.478 0 8.268 2.943 9.542 7-1.274 4.057-5.064 7-9.542 7-4.477 0-8.268-2.943-9.542-7z" stroke-linecap="round" stroke-linejoin="round"></path>
                  </svg>
                </button>
              </div>
            </div>

            <#if messagesPerField.existsError('username','password')><p class="aqua-error" role="alert">${kcSanitize(messagesPerField.getFirstError('username','password'))?no_esc}</p></#if>
            <#if realm.rememberMe && !usernameHidden??>
            <div class="flex items-center justify-between pt-1">
              <label class="flex items-center cursor-pointer select-none">
                <input type="checkbox" name="rememberMe" id="rememberMe" <#if login.rememberMe??>checked</#if> class="h-4 w-4 accent-sky-600" />
                <span class="ml-2 text-xs font-medium text-slate-600">Se souvenir de moi</span>
              </label>
            </div>

            </#if>
            <input type="hidden" name="credentialId" <#if auth.selectedCredential?has_content>value="${auth.selectedCredential}"</#if> />
            <div class="pt-2">
              <button type="submit" id="kc-login" name="login"
                class="w-full flex items-center justify-center gap-2 py-3 px-4 rounded-xl font-semibold text-sm text-white bg-linear-to-r from-sky-600 to-sky-500 hover:from-sky-700 hover:to-sky-600 focus:outline-none focus:ring-2 focus:ring-offset-2 focus:ring-sky-500 shadow-md shadow-sky-500/25 active:scale-[0.99] transition duration-150 disabled:opacity-50 disabled:cursor-not-allowed">
                <span>Accéder au centre de contrôle</span>
                <svg class="w-4 h-4" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24">
                  <path d="M14 5l7 7m0 0l-7 7m7-7H3" stroke-linecap="round" stroke-linejoin="round"></path>
                </svg>
              </button>
            </div>

</form>
</#if>
<#elseif section == "socialProviders">
<#if social?? && social.providers?has_content><div class="aqua-social"><#list social.providers as p><a class="aqua-secondary" href="${p.loginUrl}">${p.displayName!}</a></#list></div></#if>
</#if>
</@layout.registrationLayout>

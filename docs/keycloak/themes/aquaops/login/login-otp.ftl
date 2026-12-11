<#ftl output_format="HTML" auto_esc=true>
<#import "template.ftl" as layout>
<@layout.registrationLayout displayMessage=!messagesPerField.existsError('totp'); section>
<#if section == "header">Vérification MFA<#elseif section == "form">
<form id="kc-otp-login-form" class="space-y-4" action="${url.loginAction}" method="post">
<p class="text-sm text-slate-600">Saisissez le code de votre application d’authentification.</p>
<#if otpLogin.userOtpCredentials?size gt 1><fieldset><legend class="aqua-label">Appareil</legend><#list otpLogin.userOtpCredentials as credential><label class="aqua-option"><input type="radio" name="selectedCredentialId" value="${credential.id}" <#if credential.id == otpLogin.selectedCredentialId>checked</#if>> ${credential.userLabel}</label></#list></fieldset></#if>
<label for="otp" class="aqua-label">Code de vérification</label>
<input id="otp" name="otp" class="aqua-input aqua-otp" type="text" inputmode="numeric" autocomplete="one-time-code" autofocus required aria-invalid="${messagesPerField.existsError('totp')?c}">
<#if messagesPerField.existsError('totp')><p class="aqua-error" role="alert">${kcSanitize(messagesPerField.get('totp'))?no_esc}</p></#if>
<button id="kc-login" name="login" type="submit" class="aqua-button aqua-primary aqua-block">Vérifier</button>
</form>
</#if>
</@layout.registrationLayout>

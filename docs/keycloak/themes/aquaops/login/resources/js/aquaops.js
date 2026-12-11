const button = document.getElementById('aqua-password-toggle');
const password = document.getElementById('password');
if (button && password) button.addEventListener('click', () => {
  const visible = password.type === 'password';
  password.type = visible ? 'text' : 'password';
  button.setAttribute('aria-pressed', String(visible));
});

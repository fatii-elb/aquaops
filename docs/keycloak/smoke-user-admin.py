"""Run only in the disposable Compose smoke environment."""
import hashlib
import importlib.util
from pathlib import Path
import sys

spec = importlib.util.spec_from_file_location('provision', Path(__file__).with_name('provision-user-admin.py'))
p = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)

try:
    if len(sys.argv) != 2 or sys.argv[1] not in ('create', 'check'):
        raise ValueError('mode')
    kc = p.Keycloak('http://keycloak:8180')
    kc.wait(180)
    secret = (Path('/run/aquaops-user-admin') / p.SECRET_NAME).read_text(encoding='ascii')
    if not kc.verify_service(secret):
        raise ValueError('theme')
    payload, _ = kc.call('POST', '/realms/aquaops/protocol/openid-connect/token', form={
        'grant_type': 'client_credentials', 'client_id': p.CLIENT, 'client_secret': secret,
    }, auth=False)
    kc.token = payload['access_token']
    username = 'aquaops-smoke-persistence'
    if sys.argv[1] == 'create':
        kc.admin('POST', '/users', {'username': username, 'enabled': False}, expected=(201,))
    users, _ = kc.admin('GET', '/users?username=' + username + '&exact=true')
    if len(users) != 1 or users[0]['username'] != username:
        raise ValueError('user')
    # A fingerprint of a high-entropy random secret is compared by the shell,
    # never the secret itself. Output is captured and not printed by the test.
    print(hashlib.sha256(secret.encode('ascii')).hexdigest())
except (p.Failure, ValueError, OSError, KeyError):
    sys.exit('Smoke test Keycloak : opération ou persistance non validée.')

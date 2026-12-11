#!/usr/bin/env python3
"""One-shot realm provisioning. No admin credentials are passed to AquaOps."""
import argparse
import base64
import json
import os
from pathlib import Path
import secrets
import sys
import tempfile
import time
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode, quote, urlsplit
from urllib.request import Request, build_opener, HTTPRedirectHandler, ProxyHandler

REALM = 'aquaops'
CLIENT = 'aquaops-user-admin'
ROLES = {'manage-users', 'view-realm'}
SECRET_NAME = 'KEYCLOAK_USER_ADMIN_CLIENT_SECRET'

class Failure(Exception):
    pass

class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None

class Keycloak:
    def __init__(self, base):
        url = urlsplit(base)
        if url.scheme not in ('http', 'https') or not url.hostname or url.username or url.password or url.query or url.fragment:
            raise Failure('Adresse Keycloak invalide')
        if url.scheme == 'http' and url.hostname not in {'keycloak', 'localhost', '127.0.0.1', '::1'}:
            raise Failure('TLS requis pour une adresse Keycloak distante')
        self.base = base.rstrip('/')
        self.opener = build_opener(ProxyHandler({}), NoRedirect())
        self.token = None

    def call(self, method, path, body=None, *, form=None, expected=(200,), auth=True):
        headers = {'Accept': 'application/json'}
        if auth:
            headers['Authorization'] = 'Bearer ' + self.token
        data = None
        if form is not None:
            data = urlencode(form).encode()
            headers['Content-Type'] = 'application/x-www-form-urlencoded'
        elif body is not None:
            data = json.dumps(body).encode()
            headers['Content-Type'] = 'application/json'
        try:
            with self.opener.open(Request(self.base + path, data, headers, method=method), timeout=15) as response:
                status, raw = response.status, response.read()
        except HTTPError as error:
            status, raw = error.code, b''
        except (URLError, TimeoutError, OSError):
            raise Failure('Keycloak injoignable') from None
        if status not in expected:
            # Never print response bodies or request data: they can contain secrets.
            raise Failure(f'Keycloak HTTP {status} ({method}, opération de configuration)')
        return (json.loads(raw) if raw else None), status

    def wait(self, timeout):
        deadline = time.monotonic() + timeout
        while True:
            try:
                self.call('GET', f'/realms/{REALM}/.well-known/openid-configuration', auth=False)
                return
            except Failure:
                if time.monotonic() >= deadline:
                    raise Failure('Realm aquaops non disponible après le délai de démarrage') from None
                time.sleep(3)

    def login(self):
        # Optional externally supplied, authorized maintenance token for hardened realms.
        self.token = os.environ.get('AQUAOPS_PROVISION_ADMIN_TOKEN')
        if not self.token:
            user = os.environ.get('KEYCLOAK_ADMIN', '')
            password = os.environ.get('KEYCLOAK_ADMIN_PASSWORD', '')
            if not user or not password:
                raise Failure('Identité de provisionnement absente')
            payload, _ = self.call('POST', '/realms/master/protocol/openid-connect/token', form={
                'grant_type': 'password', 'client_id': 'admin-cli', 'username': user, 'password': password,
            }, auth=False)
            self.token = payload.get('access_token')
        if not self.token:
            raise Failure('Jeton de provisionnement absent')

    def admin(self, method, path='', body=None, expected=(200,)):
        return self.call(method, '/admin/realms/' + REALM + path, body, expected=expected)

    def find_client(self, name):
        clients, _ = self.admin('GET', '/clients?' + urlencode({'clientId': name}))
        exact = [c for c in clients if c.get('clientId') == name]
        if len(exact) > 1:
            raise Failure('Client technique ambigu')
        return exact[0] if exact else None

    def provision(self):
        client = self.find_client(CLIENT)
        if client is None:
            self.admin('POST', '/clients', {
                'clientId': CLIENT, 'protocol': 'openid-connect', 'enabled': True,
                'publicClient': False, 'clientAuthenticatorType': 'client-secret',
                'serviceAccountsEnabled': True, 'standardFlowEnabled': False,
                'implicitFlowEnabled': False, 'directAccessGrantsEnabled': False,
                'bearerOnly': False, 'fullScopeAllowed': True, 'redirectUris': [],
                'webOrigins': [], 'secret': secrets.token_urlsafe(48),
            }, expected=(201, 409))  # another provisioner may have created it
            client = self.find_client(CLIENT)
        if client is None:
            raise Failure('Client technique introuvable après création')
        cid = quote(client['id'], safe='')
        client, _ = self.admin('GET', '/clients/' + cid)
        if (not client.get('enabled') or client.get('publicClient') or client.get('bearerOnly')
                or client.get('protocol') != 'openid-connect'
                or client.get('clientAuthenticatorType') != 'client-secret'
                or not client.get('serviceAccountsEnabled')
                or any(client.get(k) for k in ('standardFlowEnabled', 'implicitFlowEnabled', 'directAccessGrantsEnabled'))):
            raise Failure('Client existant incompatible : aucune modification automatique de ses flux')
        management = self.find_client('realm-management')
        if not management:
            raise Failure('Client realm-management absent')
        mid = quote(management['id'], safe='')
        user, _ = self.admin('GET', '/clients/' + cid + '/service-account-user')
        uid = quote(user['id'], safe='')
        path = f'/users/{uid}/role-mappings/clients/{mid}'
        current, _ = self.admin('GET', path + '/composite')
        if {r['name'] for r in current} - ROLES:
            raise Failure('Le compte de service possède des droits realm-management supplémentaires ; intervention sécurité requise')
        mappings, _ = self.admin('GET', path)
        missing = ROLES - {r['name'] for r in mappings}
        if missing:
            targets = [self.admin('GET', f'/clients/{mid}/roles/{quote(r, safe="")}')[0] for r in sorted(missing)]
            self.admin('POST', path, targets, expected=(204,))
        secret, _ = self.admin('GET', '/clients/' + cid + '/client-secret')
        secret = secret.get('value', '')
        if not secret:
            raise Failure('Secret technique absent')
        # Validate effective client permissions before publishing the secret.
        if not self.verify_service(secret):
            self.admin('PUT', '', {'loginTheme': 'aquaops'}, expected=(204,))
            if not self.verify_service(secret):
                raise Failure('Activation du thème non confirmée')
        return secret

    def verify_service(self, secret):
        payload, _ = self.call('POST', f'/realms/{REALM}/protocol/openid-connect/token', form={
            'grant_type': 'client_credentials', 'client_id': CLIENT, 'client_secret': secret,
        }, auth=False)
        token = payload.get('access_token', '')
        try:
            encoded = token.split('.')[1]
            claims = json.loads(base64.urlsafe_b64decode(encoded + '=' * (-len(encoded) % 4)))
        except (IndexError, ValueError):
            raise Failure('Jeton technique illisible') from None
        effective = set(claims.get('resource_access', {}).get('realm-management', {}).get('roles', []))
        if effective != ROLES:
            raise Failure('Permissions effectives du jeton différentes des deux rôles attendus')
        if set(claims.get('realm_access', {}).get('roles', [])) & {'administrateur', 'superviseur', 'operateur', 'technicien'}:
            raise Failure('Le compte technique ne doit pas disposer de rôles métier')
        admin_token = self.token
        self.token = token
        try:
            self.admin('GET', '/users?first=0&max=1')
            self.admin('GET', '/roles/technicien')
            realm, _ = self.admin('GET')
            return realm.get('loginTheme') == 'aquaops'
        finally:
            self.token = admin_token



def write_secret(directory, secret):
    """Publish only after validation; atomic replace on the same volume."""
    directory = Path(directory)
    directory.mkdir(parents=True, exist_ok=True)
    fd, temp = tempfile.mkstemp(prefix='.pending-', dir=directory)
    try:
        with os.fdopen(fd, 'w', encoding='ascii') as out:
            out.write(secret)
        # Volume is mounted only by the provisioner and assets-service. The
        # latter runs as non-root, and the host launcher uses a read-only mount.
        os.chmod(temp, 0o444)
        os.replace(temp, directory / SECRET_NAME)
    finally:
        if os.path.exists(temp):
            os.unlink(temp)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--output-dir', default='/run/aquaops-user-admin')
    parser.add_argument('--timeout', type=int, default=180)
    args = parser.parse_args()
    try:
        kc = Keycloak(os.environ.get('KEYCLOAK_BASE_URL', 'http://keycloak:8180'))
        kc.wait(args.timeout)
        previous = Path(args.output_dir) / SECRET_NAME
        secret = previous.read_text(encoding='ascii').strip() if previous.is_file() else ''
        try:
            reusable = bool(secret) and kc.verify_service(secret)
        except Failure:
            reusable = False
        if not reusable:
            kc.login()
            secret = kc.provision()
            write_secret(args.output_dir, secret)
        print('Keycloak : client, rôles effectifs, accès API et thème validés.')
    except (Failure, OSError, ValueError, KeyError, TypeError) as error:
        # Only our controlled error messages are safe to emit.
        print('Provisionnement refusé : ' + (str(error) if isinstance(error, Failure) else 'configuration ou réponse invalide'), file=sys.stderr)
        return 1
    return 0

if __name__ == '__main__':
    sys.exit(main())

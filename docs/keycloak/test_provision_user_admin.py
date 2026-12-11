"""Contract tests with a local fake Keycloak, no real credentials or Docker."""
import base64
import importlib.util
import io
import json
import os
from pathlib import Path
import sys
import tempfile
import threading
import unittest
from contextlib import redirect_stdout, redirect_stderr
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit, parse_qs
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('provision_user_admin', Path(__file__).with_name('provision-user-admin.py'))
p = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)


def jwt(roles, business=()):
    claims = {'resource_access': {'realm-management': {'roles': sorted(roles)}}, 'realm_access': {'roles': list(business)}}
    return 'header.' + base64.urlsafe_b64encode(json.dumps(claims).encode()).decode().rstrip('=') + '.signature'


class Fake:
    def __init__(self):
        self.client = None
        self.roles = set()
        self.theme = 'keycloak'
        self.creates = self.grants = self.logins = self.theme_writes = 0
        self.fail_admin = self.fail_read = self.bad_token = False
        self.token_roles = None
        self.business = []
        self.service_token = ''
        self.account_reads = 0
        self.user_data = [{'id': 'original-user', 'username': 'unchanged'}]

    def response(self, method, url, body, auth):
        u = urlsplit(url)
        path, q = u.path, parse_qs(u.query)
        if path.endswith('/.well-known/openid-configuration'):
            return 200, {'issuer': 'test'}
        if path == '/realms/master/protocol/openid-connect/token':
            self.logins += 1
            return (401, {}) if self.fail_admin else (200, {'access_token': 'maintenance-token'})
        if path == '/realms/aquaops/protocol/openid-connect/token':
            if not self.client or body.get('client_secret') != [self.client['secret']]:
                return 401, {}
            roles = self.roles if self.token_roles is None else self.token_roles
            self.service_token = 'invalid' if self.bad_token else jwt(roles, self.business)
            return 200, {'access_token': self.service_token}
        if not path.startswith('/admin/realms/aquaops'):
            return 404, {}
        endpoint = path.removeprefix('/admin/realms/aquaops')
        if auth == 'Bearer ' + self.service_token and self.service_token:
            if method != 'GET': return 403, {}
            if endpoint == '/users':
                self.account_reads += 1
                return (403, {}) if self.fail_read else (200, self.user_data)
            if endpoint == '/roles/technicien': return 200, {'name': 'technicien'}
            if endpoint == '': return 200, {'loginTheme': self.theme}
            return 403, {}
        if auth != 'Bearer maintenance-token': return 401, {}
        if endpoint == '/clients' and method == 'GET':
            if q.get('clientId') == ['realm-management']: return 200, [{'id': 'rm', 'clientId': 'realm-management'}]
            return 200, [self.client] if self.client else []
        if endpoint == '/clients' and method == 'POST':
            self.creates += 1
            if self.client: return 409, {}
            self.client = dict(body, id='cid')
            return 201, None
        if endpoint == '/clients/cid': return 200, self.client
        if endpoint == '/clients/cid/service-account-user': return 200, {'id': 'sa'}
        if endpoint == '/clients/cid/client-secret': return 200, {'value': self.client['secret']}
        if endpoint == '/users/sa/role-mappings/clients/rm' and method == 'POST':
            self.grants += 1
            self.roles.update(r['name'] for r in body)
            return 204, None
        if endpoint in ['/users/sa/role-mappings/clients/rm', '/users/sa/role-mappings/clients/rm/composite']:
            return 200, [{'name': x} for x in sorted(self.roles)]
        if endpoint.startswith('/clients/rm/roles/'):
            return 200, {'name': endpoint.split('/')[-1], 'id': endpoint.split('/')[-1]}
        if endpoint == '' and method == 'PUT':
            self.theme_writes += 1
            self.theme = body['loginTheme']
            return 204, None
        return 404, {}


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_): pass
    def run_request(self):
        raw = self.rfile.read(int(self.headers.get('Content-Length', 0)))
        body = (parse_qs(raw.decode()) if 'form-urlencoded' in self.headers.get('Content-Type', '') else json.loads(raw)) if raw else None
        status, payload = self.server.fake.response(self.command, self.path, body, self.headers.get('Authorization'))
        self.send_response(status)
        self.send_header('Content-Type', 'application/json')
        self.end_headers()
        if payload is not None: self.wfile.write(json.dumps(payload).encode())
    do_GET = do_POST = do_PUT = run_request


class ProvisionTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.fake = Fake()
        self.server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        self.server.fake = self.fake
        thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        thread.start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(thread.join, 2)
        self.addCleanup(self.server.shutdown)
        self.env = {'KEYCLOAK_BASE_URL': f'http://127.0.0.1:{self.server.server_port}', 'KEYCLOAK_ADMIN': 'test-admin', 'KEYCLOAK_ADMIN_PASSWORD': 'fixture-not-a-real-credential'}
        self.out = Path(self.tmp.name) / p.SECRET_NAME

    def invoke(self):
        stdout, stderr = io.StringIO(), io.StringIO()
        with patch.dict(os.environ, self.env, clear=True), patch.object(sys, 'argv', ['script', '--output-dir', self.tmp.name, '--timeout', '1']), redirect_stdout(stdout), redirect_stderr(stderr):
            rc = p.main()
        if self.fake.client:
            self.assertNotIn(self.fake.client['secret'], stdout.getvalue() + stderr.getvalue())
        self.assertNotIn(self.env['KEYCLOAK_ADMIN_PASSWORD'], stdout.getvalue() + stderr.getvalue())
        return rc

    def test_fresh_install_and_roles(self):
        self.assertEqual(self.invoke(), 0)
        self.assertEqual(self.fake.roles, p.ROLES)
        self.assertEqual(self.fake.theme, 'aquaops')
        self.assertEqual(self.fake.creates, 1)
        self.assertEqual(self.out.read_text(), self.fake.client['secret'])
        self.assertEqual(self.out.stat().st_mode & 0o777, 0o444)
        self.assertFalse(self.fake.client['standardFlowEnabled'])
        self.assertFalse(self.fake.client['directAccessGrantsEnabled'])
        self.assertEqual(self.fake.user_data[0]['username'], 'unchanged')

    def test_restart_no_admin_or_rotation(self):
        self.assertEqual(self.invoke(), 0)
        secret = self.out.read_text()
        self.fake.fail_admin = True
        self.assertEqual(self.invoke(), 0)
        self.assertEqual(self.fake.logins, 1)
        self.assertEqual(self.fake.creates, 1)
        self.assertEqual(self.fake.grants, 1)
        self.assertEqual(self.out.read_text(), secret)

    def test_missing_volume_existing_client_reuse(self):
        self.assertEqual(self.invoke(), 0)
        self.out.unlink()
        secret = self.fake.client['secret']
        self.assertEqual(self.invoke(), 0)
        self.assertEqual(self.fake.creates, 1)
        self.assertEqual(self.out.read_text(), secret)

    def test_mismatched_cached_secret_is_repaired(self):
        self.assertEqual(self.invoke(), 0)
        self.out.unlink()
        self.out.write_text('obsolete-fixture')
        self.assertEqual(self.invoke(), 0)
        self.assertEqual(self.out.read_text(), self.fake.client['secret'])

    def test_extra_roles_refused_without_mutation(self):
        self.assertEqual(self.invoke(), 0)
        self.out.unlink()
        self.fake.roles.add('realm-admin')
        self.assertEqual(self.invoke(), 1)
        self.assertFalse(self.out.exists())
        self.assertEqual(self.fake.grants, 1)

    def test_effective_roles_not_just_mapping(self):
        self.fake.token_roles = {'view-realm'}
        self.assertEqual(self.invoke(), 1)
        self.assertFalse(self.out.exists())

    def test_api_permission_failure_prevents_publication(self):
        self.fake.fail_read = True
        self.assertEqual(self.invoke(), 1)
        self.assertFalse(self.out.exists())

    def test_invalid_token_refused(self):
        self.fake.bad_token = True
        self.assertEqual(self.invoke(), 1)
        self.assertFalse(self.out.exists())

    def test_interactive_client_refused(self):
        self.assertEqual(self.invoke(), 0)
        self.out.unlink()
        self.fake.client['standardFlowEnabled'] = True
        self.assertEqual(self.invoke(), 1)
        self.assertFalse(self.out.exists())

    def test_admin_authentication_failure(self):
        self.fake.fail_admin = True
        self.assertEqual(self.invoke(), 1)
        self.assertFalse(self.out.exists())
        self.assertIsNone(self.fake.client)

    def test_business_role_refused(self):
        self.fake.business = ['administrateur']
        self.assertEqual(self.invoke(), 1)
        self.assertFalse(self.out.exists())

    def test_remote_http_refused(self):
        with self.assertRaises(p.Failure): p.Keycloak('http://remote.example')

if __name__ == '__main__': unittest.main()

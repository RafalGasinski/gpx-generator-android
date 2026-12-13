"""Issue a scoped, expiring tester token. Signing secret stays on the operator computer/Worker."""
import argparse
import base64
import hashlib
import hmac
import json
import os
import time
import uuid


def issue(secret, subject, expires):
    if len(secret) < 32:
        raise ValueError('TOKEN_SIGNING_KEY must contain at least 32 characters')
    subject = str(uuid.UUID(subject))
    payload = json.dumps(dict(sub=subject, exp=expires, scope='gpx-upload'), separators=(',', ':')).encode()
    encode = lambda value: base64.urlsafe_b64encode(value).rstrip(b'=')
    part = encode(payload)
    return (part + b'.' + encode(hmac.new(secret.encode(), part, hashlib.sha256).digest())).decode()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--hours', type=int, default=24)
    parser.add_argument('--subject', default=str(uuid.uuid4()), help='Reuse tester UUID to keep its upload rate limit')
    args = parser.parse_args()
    if not 1 <= args.hours <= 168:
        parser.error('--hours must be between 1 and 168')
    try:
        print(issue(os.environ.get('TOKEN_SIGNING_KEY', ''), args.subject, int(time.time()) + args.hours * 3600))
    except ValueError as error:
        parser.exit(1, f'{error}\n')

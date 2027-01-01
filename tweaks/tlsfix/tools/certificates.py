"""certificates.py <Mozilla's cacert.pem> <file>: the certificates with the names that Android 4 looks for.

Each line of the result: the hash of the subject as OpenSSL made it before 1.0, a space, the certificate in base64.
"""
import base64
import hashlib
import re
import sys


def item(der, at):
    """(start of the content, end) of the DER item at this place."""
    size = der[at + 1]
    at += 2
    if size & 128:
        n = size & 127
        size = int.from_bytes(der[at:at + n], "big")
        at += n
    return at, at + size


def subject(der):
    at = item(der, item(der, 0)[0])[0]
    if der[at] == 0xA0:  # the version
        at = item(der, at)[1]
    for _ in range(4):  # serial number, algorithm, issuer, validity
        at = item(der, at)[1]
    return der[at:item(der, at)[1]]


lines = []
with open(sys.argv[1], encoding="utf-8") as f:
    for body in re.findall("-----BEGIN CERTIFICATE-----(.*?)-----END", f.read(), re.S):
        der = base64.b64decode(body)
        name = "%08x" % int.from_bytes(hashlib.md5(subject(der)).digest()[:4], "little")
        lines.append(name + " " + base64.b64encode(der).decode())
with open(sys.argv[2], "w") as f:
    f.write("\n".join(sorted(lines)) + "\n")
print(len(lines), "certificates")

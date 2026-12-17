import socket
import struct
import sys
import time


def pack(req_id, ptype, payload):
    body = struct.pack('<ii', req_id, ptype) + payload.encode('utf-8') + b'\x00\x00'
    return struct.pack('<i', len(body)) + body


def read_packet(sock):
    raw = sock.recv(4)
    if len(raw) < 4:
        return None, None, None
    (length,) = struct.unpack('<i', raw)
    data = b''
    while len(data) < length:
        chunk = sock.recv(length - len(data))
        if not chunk:
            break
        data += chunk
    req_id, ptype = struct.unpack('<ii', data[:8])
    payload = data[8:-2].decode('utf-8', 'replace')
    return req_id, ptype, payload


def main():
    host, port, password = '127.0.0.1', int(sys.argv[1]), sys.argv[2]
    commands = sys.argv[3:]

    sock = socket.create_connection((host, port), timeout=15)
    sock.sendall(pack(1, 3, password))
    _, _, auth = read_packet(sock)
    if auth is None:
        print('RCON: no auth reply')
        return 1
    print('RCON auth reply:', auth)

    for index, cmd in enumerate(commands):
        sock.sendall(pack(100 + index, 2, cmd))
        _, _, payload = read_packet(sock)
        print(f'--- {cmd}\n{payload}')

    sock.close()
    return 0


if __name__ == '__main__':
    sys.exit(main())

"""LAN address lookup and mDNS advertising."""
import ipaddress
import socket

from zeroconf import ServiceInfo
from zeroconf.asyncio import AsyncZeroconf


def local_addresses():
    found = []
    probe = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        probe.connect(("192.0.2.1", 9))  # no packet is sent; this only picks the route
        found.append(probe.getsockname()[0])
    except OSError:
        pass
    finally:
        probe.close()
    try:
        found += socket.gethostbyname_ex(socket.gethostname())[2]
    except OSError:
        pass
    return [a for a in dict.fromkeys(found)
            if ipaddress.ip_address(a).is_private and not a.startswith("127.")]


async def advertise(name, port):
    zeroconf = AsyncZeroconf()
    info = ServiceInfo(
        "_keylink._tcp.local.", f"{name.replace('.', '-')}._keylink._tcp.local.",
        addresses=[socket.inet_aton(a) for a in local_addresses()], port=port,
        properties={"platform": "windows"}, server=f"{socket.gethostname().split('.')[0]}.local.")
    await zeroconf.async_register_service(info, allow_name_change=True)
    return zeroconf

"""Simulated Canyon ECLIPS for the Android emulator. The passkey is 000570.

pip install "bumble[android]"
python fake_bike.py android-netsim:localhost:<grpc.port from $XDG_RUNTIME_DIR/netsim.ini> [asleep|full|gaps]
"""

import asyncio
import math
import random
import sys
import time

from bumble.device import AdvertisingData, Device
from bumble.gatt import Characteristic, CharacteristicValue, Service
from bumble.hci import Address
from bumble.keys import JsonKeyStore
from bumble.pairing import PairingConfig, PairingDelegate
from bumble.transport import open_transport

ADDRESS = "FA:00:00:00:00:01"
NAME = "Canyon Power Supply"
PASSKEY = 570
BATTERY = 78
UUID = "6E40000{}-B5A3-F393-E0A9-E50E24DCCA9E"

lights = {"FL": 0, "RL": 1}
start = time.time()


class Passkey(PairingDelegate):
    def __init__(self):
        super().__init__(PairingDelegate.DISPLAY_OUTPUT_ONLY)

    async def generate_passkey(self):
        return PASSKEY

    async def display_number(self, number, digits=6):
        print(f"passkey {number:06d}", flush=True)


MODE = sys.argv[2] if len(sys.argv) > 2 else "riding"


def info():
    speed = max(0, int(22 + 8 * math.sin((time.time() - start) / 9) + random.uniform(-1, 1)))
    current = speed * 22 - 430
    charger = 3 if current > 0 else 0
    if MODE == "gaps":  # Seen on a real bike with the lights on: most readings lack the current.
        charger, current = 0, random.choice((-374, 0, 0))
    elif MODE != "riding":
        speed = 0
        charger, current = (255, -7) if MODE == "asleep" else (6, 0)
    return (
        f"UID: cps_02\nChg: {charger}, 0\niBat: {current} mA\nVBat: 7616 mV\n"
        f"SOC: {BATTERY}%\nUSB: 1\nFL: {lights['FL']}\nRL: {lights['RL']}\nBL: 1\nSpeed: {speed} km/h\n"
        f"FW: 0.1.2\nPower State: {int(MODE == 'asleep')}\nCount: 2736\nTPS_COMM_Fail: 0\nEEPROM_Ver: 0006\nPaired_Conn: 2\n"
        "VAC1: 3789\nVAC2: 0\n"
    )


async def main():
    async with await open_transport(sys.argv[1]) as hci:
        device = Device.with_hci(NAME, Address(ADDRESS), hci.source, hci.sink)
        device.keystore = JsonKeyStore("bike", "fake_bike_keys.json")

        async def handle(command):
            if command == 0x0E:
                reply = info().encode()
                for i in range(0, len(reply), 100):
                    await device.notify_subscribers(tx, reply[i : i + 100])
                return
            print(f"command {command:#04x}", flush=True)
            if command in (3, 4, 5, 6):
                lights["FL" if command < 5 else "RL"] = command % 2
                await device.notify_subscribers(tx, f"Event received: {command + 132}".encode())

        permissions = Characteristic.Permissions
        tx = Characteristic(
            UUID.format(3),
            Characteristic.Properties.NOTIFY,
            permissions.READABLE | permissions.READ_REQUIRES_AUTHENTICATION,
        )
        rx = Characteristic(
            UUID.format(2),
            Characteristic.Properties.WRITE,
            permissions.WRITEABLE | permissions.WRITE_REQUIRES_AUTHENTICATION,
            CharacteristicValue(write=lambda _, value: asyncio.create_task(handle(value[0])) and None),
        )
        device.add_service(Service(UUID.format(1), [rx, tx]))
        device.pairing_config_factory = lambda _: PairingConfig(
            sc=True,
            mitm=True,
            bonding=True,
            delegate=Passkey(),
            identity_address_type=PairingConfig.AddressType.RANDOM,
        )
        device.on("connection", lambda _: print("connected", flush=True))
        await device.power_on()
        device.advertising_data = bytes(
            AdvertisingData([
                (AdvertisingData.FLAGS, b"\x06"),
                (AdvertisingData.MANUFACTURER_SPECIFIC_DATA, b"\xc7\x0e" + bytes([BATTERY]) + ADDRESS.encode()),
            ])
        )
        device.scan_response_data = bytes(
            AdvertisingData([(AdvertisingData.COMPLETE_LOCAL_NAME, NAME.encode())])
        )
        await device.start_advertising(auto_restart=True)
        print("advertising", flush=True)
        await hci.source.terminated


asyncio.run(main())

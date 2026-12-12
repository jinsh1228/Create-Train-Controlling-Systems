"""Read shipped worlds and calculate a CEE 1.1.4 / CFS 0.16.0 power budget.

Requires nbtlib 2.0.4 (and its numpy dependency). Does not change world files.
The feeder calculation is a reduced DC circuit, not a Minecraft integration test.
"""
import argparse
import gzip
import hashlib
import io
import json
import math
from pathlib import Path
import zipfile
import zlib

import nbtlib
import numpy as np

ROOT = Path(__file__).resolve().parents[1]
NOMINAL_VOLTS = 3000.0
COPPER_OHMS_PER_METRE = .005
COPPER_MAX_HEAT = 5000.0
COOLING_PER_SIMULATION = 33.3
EFFICIENCIES = {"GTO": .8, "IGBT": .92, "SiC": .98}
MECHANICAL_WATTS = {"GTO": 300_000, "IGBT": 600_000, "SiC": 1_000_000}


def nbt_bytes(data):
    return nbtlib.File.parse(io.BytesIO(data))


def region_chunks(data):
    """Read stored chunks without extracting or trusting archive paths."""
    for index in range(1024):
        offset = int.from_bytes(data[index * 4:index * 4 + 3], "big") * 4096
        if not offset:
            continue
        length = int.from_bytes(data[offset:offset + 4], "big")
        compression = data[offset + 4]
        payload = data[offset + 5:offset + 4 + length]
        if compression == 1:
            payload = gzip.decompress(payload)
        elif compression == 2:
            payload = zlib.decompress(payload)
        elif compression != 3:
            raise ValueError(f"Unsupported region compression {compression}")
        yield nbt_bytes(payload)


def audit_world(path):
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        prefix, = [n[:-len("level.dat")] for n in names if n.count("/") == 1 and n.endswith("/level.dat")]

        def saved(name):
            return nbt_bytes(gzip.decompress(archive.read(prefix + "data/" + name + ".dat")))["data"]

        devices = saved("simulated_devices")
        # CEE stores device type, position, and persistent simulation data together.
        sources = []

        def find_sources(value):
            if isinstance(value, dict):
                if any(str(v) == "electroenergetics:creative_battery" for v in value.values()):
                    sources.append(value)
                for child in value.values():
                    find_sources(child)
            elif isinstance(value, (list, nbtlib.List)):
                for child in value:
                    find_sources(child)

        find_sources(devices)
        blocks = {}
        for name in names:
            if name.startswith(prefix + "region/") and name.endswith(".mca"):
                for chunk in region_chunks(archive.read(name)):
                    for block in chunk.get("block_entities", []):
                        if str(block.get("id", "")) == "electroenergetics:creative_battery":
                            blocks[tuple(int(block[k]) for k in ("x", "y", "z"))] = block
        batteries = []
        for source in sources:
            pos = tuple(map(int, source["Pos"]))
            data = source["Data"]
            block = blocks[pos]
            scroll = int(block["ScrollValue"])
            volts = float(data["Voltage"])
            batteries.append({"position": pos, "device_volts": volts, "scroll_value": scroll,
                              "setting_volts": scroll / 1000, "settings_match_device": scroll / 1000 == volts,
                              "ac_frequency": float(data.get("ACFrequency", 0))})
        assemblies = saved("create_frontier_science_train_assemblies")["Trains"]
        trains = saved("create_tracks")["Trains"]
        train_data = []
        for train in trains:
            assembly, = [a for a in assemblies if list(a["Id"]) == list(train["Id"])]
            train_data.append({"name": json.loads(str(train["Name"])),
                               "mass_kg": float(assembly["Performance"]["Kilograms"]),
                               "rated_mechanical_watts": float(assembly["Performance"]["RatedWatts"]),
                               "rated_electric_mechanical_watts": float(assembly["Electric"]),
                               "efficiency": float(assembly["Efficiency"]),
                               "battery_count": int(train["CEEAccumulators"]),
                               "battery_charge": float(train["CEEAccumulatorCharge"])})
        return {"file": path.name, "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
                "sources": sorted(batteries, key=lambda b: b["position"]), "trains": train_data}


def feeder(length, count, kind, position=None, charging=False, wire_ohms_per_metre=COPPER_OHMS_PER_METRE):
    """Two ideal 3000 V stations, copper positive feeder, 0.1 ohm/train return.

    Constant nominal-referenced resistance follows CFS configureLoad. No source,
    transformer or contact resistance is included, so this is an optimistic case.
    """
    points = [length * (i + .5) / count for i in range(count)] if position is None else [length * position]
    count = len(points)
    watts = MECHANICAL_WATTS[kind] / EFFICIENCIES[kind] + 2000 + (40000 if charging else 0)
    load_ohms = NOMINAL_VOLTS ** 2 / watts
    conductance = np.zeros((count, count))
    right = np.zeros(count)
    all_points = [0] + points + [length]
    for i in range(count):
        conductance[i, i] += 1 / (load_ohms + .1)
        for neighbor in (i - 1, i + 1):
            distance = abs(all_points[i + 1] - all_points[neighbor + 1])
            g = 1 / (wire_ohms_per_metre * distance)
            conductance[i, i] += g
            if neighbor < 0 or neighbor >= count:
                right[i] += NOMINAL_VOLTS * g
            else:
                conductance[i, neighbor] -= g
    node_volts = np.linalg.solve(conductance, right)
    amps = node_volts / (load_ohms + .1)
    terminal = amps * load_ohms
    left = (NOMINAL_VOLTS - node_volts[0]) / (points[0] * wire_ohms_per_metre)
    right_amps = (NOMINAL_VOLTS - node_volts[-1]) / ((length - points[-1]) * wire_ohms_per_metre)
    input_watts = (left + right_amps) * NOMINAL_VOLTS
    load_watts = float(np.sum(amps ** 2 * load_ohms))
    # Kirchhoff's current balance is also a useful numerical integrity check.
    assert abs(left + right_amps - sum(amps)) < 1e-7
    assert input_watts >= load_watts
    return {"station_spacing_m": length, "trains": count, "kind": kind, "charging": charging,
            "wire_ohms_per_metre": wire_ohms_per_metre,
            "position_fraction": position, "lowest_train_volts": float(min(terminal)),
            "largest_station_branch_amps": float(max(left, right_amps)),
            "largest_train_amps": float(max(amps)), "source_watts": float(input_watts),
            "load_watts": load_watts, "line_and_return_loss_watts": float(input_watts - load_watts)}


def calculations():
    loads = []
    for kind, mechanical in MECHANICAL_WATTS.items():
        electrical = mechanical / EFFICIENCIES[kind]
        loads.append({"kind": kind, "mechanical_watts": mechanical, "efficiency": EFFICIENCIES[kind],
                      "electrical_drive_watts": electrical, "one_car_auxiliary_watts": 2000,
                      "total_watts_no_charge": electrical + 2000,
                      "amps_at_3000v_no_charge": (electrical + 2000) / NOMINAL_VOLTS,
                      "amps_at_3000v_with_charge": (electrical + 42000) / NOMINAL_VOLTS,
                      "watts_at_300v_same_resistance": (electrical + 2000) / 100,
                      "cee_acceleration_40000w_multiple": (electrical + 2000) / 40000})
    generators = []
    for rotors, rpm in [(1, 256), (2, 256), (4, 256), (8, 256), (16, 128), (13, 256), (16, 256)]:
        watts = rotors * 12 * rpm * 48
        generators.append({"rotors": rotors, "magnets_per_rotor": 12, "rpm": rpm,
                           "rated_electrical_watts": watts, "open_circuit_volts": watts / 100,
                           "mechanical_stress_su": rotors * 12.125 * 48 * rpm})
    grid = [feeder(length, n, kind) for length in [200, 500, 1000]
            for n in [1, 4, 8] for kind in EFFICIENCIES]
    near = [feeder(length, 1, kind, .01) for length in [200, 500, 1000] for kind in EFFICIENCIES]
    proposed = [feeder(length, n, kind, charging=charging, wire_ohms_per_metre=.0025)
                for length in [500, 1000] for n in [1, 4, 8] for kind in EFFICIENCIES for charging in [False, True]]
    # Existing 34-sink schematic, both cores filled with transformer oil.
    sinks = [(x, y, z) for x in (2, 3, 5, 6) for z in range(3, 7) for y in (1, 2)] + [(4, 1, 3), (4, 1, 6)]
    cooling_indicator = 60000 * (1 + sum(1 / math.sqrt(math.dist(pos, (4, 1, 4.5))) for pos in sinks))
    return {"assumptions": {"nominal_volts": NOMINAL_VOLTS, "copper_ohms_per_metre": COPPER_OHMS_PER_METRE,
                             "copper_max_heat_index": COPPER_MAX_HEAT,
                             "cooling_per_finishSimulation": COOLING_PER_SIMULATION,
                             "steady_current_at_copper_max_heat_amps": COOLING_PER_SIMULATION * (1 + COPPER_MAX_HEAT / 1000),
                             "thermal_current_clamp_amps": 1000,
                             "existing_substation_34_sink_cooling_indicator_watts": cooling_indicator,
                             "cee_fuse_default_max_amperage": 500,
                             "warning": "Reduced constant-resistance DC calculation; not measured Minecraft driving or generator output."},
            "one_car_loads": loads, "cee_alternators_default_config": generators,
            "two_ended_feeder_sweep": grid, "near_station_one_percent": near,
            "proposed_high_capacity_catenary_sweep": proposed}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("worlds", nargs="*", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    worlds = args.worlds or sorted((ROOT / "worlds").glob("cfs-railway-test-*.zip"))
    result = {"scope": "CFS 0.16.0 acceleration/capacity update / CEE 1.21.1-1.1.4 / RnR 19c70d79 (generation unchanged at 108ef153). Feeder sweep uses FULL rated loads, not the new demand-limited driving measurements.",
              "world_audits": [audit_world(path) for path in worlds], "calculations": calculations()}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n")
    mismatches = sum(not s["settings_match_device"] for w in result["world_audits"] for s in w["sources"])
    print(f"Audited {len(worlds)} worlds; {mismatches} source setting/device mismatches; wrote {args.output}")


if __name__ == "__main__":
    main()

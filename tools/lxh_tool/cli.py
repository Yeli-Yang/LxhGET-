"""Unified structured-JSON CLI for deterministic publishing and local CI verification."""

from __future__ import annotations

import argparse
from datetime import date, timedelta
import json
from pathlib import Path
import sys
from typing import Any

from lxh_tool.crop import parse_subject_box
from lxh_tool.fixtures import generate_fixture
from lxh_tool.hygiene import check_repo_hygiene
from lxh_tool.preview import generate_qa_preview
from lxh_tool.register import ConflictError, register_issue, remove_issue
from lxh_tool.schedule import compute_next_expected
from lxh_tool.stage import stage_site
from lxh_tool.verify import verify_dist

EXIT_OK = 0
EXIT_ARG_ERROR = 2
EXIT_VALIDATION_ERROR = 3
EXIT_CONFLICT = 4
EXIT_IO_ERROR = 5


def _default_schema_dir() -> Path:
    return Path(__file__).resolve().parents[2] / "schema"


def _make_payload(
    command: str,
    exit_code: int,
    data: dict[str, Any] | None = None,
    warnings: list[str] | None = None,
    errors: list[str] | None = None,
) -> dict[str, Any]:
    return {
        "ok": exit_code == EXIT_OK,
        "command": command,
        "exit_code": exit_code,
        "warnings": warnings or [],
        "errors": errors or [],
        "data": data or {},
    }


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="lxh-tool", description="LxhGET- deterministic publishing CLI")
    sub = parser.add_subparsers(dest="command", required=True)

    p_next = sub.add_parser("next", help="Compute next expected solar term date and poll window")
    p_next.add_argument("--cadence", default="solar_terms", choices=["solar_terms", "none"])
    p_next.add_argument("--from", dest="from_date", default=None, help="YYYY-MM-DD anchor date")
    p_next.add_argument("--latest-date", default=None, help="YYYY-MM-DD already published latest date")

    p_prev = sub.add_parser("preview", help="Generate local-only 5-device lockscreen QA preview sheet")
    p_prev.add_argument("--input", required=True)
    p_prev.add_argument("--issue", required=True)
    p_prev.add_argument("--box", required=True, help="x,y,w,h normalized [0..1]")
    p_prev.add_argument("--private-dir", required=True)

    p_reg = sub.add_parser("register", help="Register original artwork and subject box into private dir")
    p_reg.add_argument("--input", required=True)
    p_reg.add_argument("--issue", required=True)
    p_reg.add_argument("--date", required=True, help="YYYY-MM-DD")
    p_reg.add_argument("--title", required=True)
    p_reg.add_argument("--term-key", default=None)
    p_reg.add_argument("--box", required=True, help="x,y,w,h normalized [0..1]")
    p_reg.add_argument("--source-credit", required=True)
    p_reg.add_argument("--source-url", default=None)
    p_reg.add_argument("--private-dir", required=True)
    p_reg.add_argument("--revise", action="store_true")

    p_rm = sub.add_parser("remove", help="Mark an issue as removed from publication (keeps archive)")
    p_rm.add_argument("--issue", required=True)
    p_rm.add_argument("--private-dir", required=True)

    p_stage = sub.add_parser("stage", help="Assemble whitelist-only static dist/ for Cloudflare Workers")
    p_stage.add_argument("--config", required=True)
    p_stage.add_argument("--web-dist", default=None, help="Built web/dist directory (required for full/site modes)")
    p_stage.add_argument("--private-dir", required=True)
    p_stage.add_argument("--out", required=True)
    p_stage.add_argument("--mode", default="full", choices=["full", "site", "content"])
    p_stage.add_argument("--schema-dir", default=None)
    p_stage.add_argument("--today", default=None, help="Override today YYYY-MM-DD (testing)")

    p_ver = sub.add_parser("verify", help="Verify staged dist/ before wrangler deploy")
    p_ver.add_argument("--dist", required=True)
    p_ver.add_argument("--mode", default="full", choices=["full", "site", "content"])
    p_ver.add_argument("--schema-dir", default=None)

    p_hyg = sub.add_parser("check-hygiene", help="Scan public repo for leaked secrets or unauthorized images")
    p_hyg.add_argument("--repo", required=True)

    p_fix = sub.add_parser("gen-fixtures", help="Generate synthetic geometric test issues in private dir")
    p_fix.add_argument("--private-dir", required=True)
    p_fix.add_argument("--count", type=int, default=4)

    return parser


def run_cli(argv: list[str]) -> tuple[int, dict[str, Any]]:
    parser = _build_parser()
    try:
        args = parser.parse_args(argv)
    except SystemExit as exc:
        if exc.code == 0:
            return EXIT_OK, _make_payload("help", EXIT_OK)
        return EXIT_ARG_ERROR, _make_payload("cli", EXIT_ARG_ERROR, errors=["Invalid command-line arguments"])

    cmd = args.command
    try:
        if cmd == "next":
            from_d = date.fromisoformat(args.from_date) if args.from_date else None
            latest_d = date.fromisoformat(args.latest_date) if args.latest_date else None
            nxt = compute_next_expected(args.cadence, from_date=from_d, latest_issue_date=latest_d)
            return EXIT_OK, _make_payload(cmd, EXIT_OK, data={"next_expected": nxt})

        if cmd == "preview":
            box = parse_subject_box(args.box)
            data, warnings = generate_qa_preview(
                input_path=Path(args.input),
                issue_id=args.issue,
                box=box,
                private_dir=Path(args.private_dir),
            )
            return EXIT_OK, _make_payload(cmd, EXIT_OK, data=data, warnings=warnings)

        if cmd == "register":
            box = parse_subject_box(args.box)
            data = register_issue(
                input_path=Path(args.input),
                issue_id=args.issue,
                date_str=args.date,
                title=args.title,
                box=box,
                source_credit=args.source_credit,
                source_url=args.source_url,
                term_key=args.term_key,
                private_dir=Path(args.private_dir),
                revise=args.revise,
            )
            return EXIT_OK, _make_payload(cmd, EXIT_OK, data=data)

        if cmd == "remove":
            data = remove_issue(issue_id=args.issue, private_dir=Path(args.private_dir))
            return EXIT_OK, _make_payload(cmd, EXIT_OK, data=data)

        if cmd == "stage":
            schema_dir = Path(args.schema_dir) if args.schema_dir else _default_schema_dir()
            today_d = date.fromisoformat(args.today) if args.today else None
            web_dist_p = Path(args.web_dist) if args.web_dist else None
            data, warnings = stage_site(
                config_path=Path(args.config),
                web_dist=web_dist_p,
                private_dir=Path(args.private_dir),
                out_dist=Path(args.out),
                schema_dir=schema_dir,
                today=today_d,
                mode=args.mode,
            )
            return EXIT_OK, _make_payload(cmd, EXIT_OK, data=data, warnings=warnings)

        if cmd == "verify":
            schema_dir = Path(args.schema_dir) if args.schema_dir else _default_schema_dir()
            data, warnings, errors = verify_dist(
                dist_dir=Path(args.dist),
                schema_dir=schema_dir,
                mode=args.mode,
            )
            code = EXIT_OK if not errors else EXIT_VALIDATION_ERROR
            return code, _make_payload(cmd, code, data=data, warnings=warnings, errors=errors)

        if cmd == "check-hygiene":
            data, warnings, errors = check_repo_hygiene(repo_root=Path(args.repo))
            code = EXIT_OK if not errors else EXIT_VALIDATION_ERROR
            return code, _make_payload(cmd, code, data=data, warnings=warnings, errors=errors)

        if cmd == "gen-fixtures":
            priv = Path(args.private_dir)
            raw_dir = priv / "raw"
            raw_dir.mkdir(parents=True, exist_ok=True)
            samples = [
                ("2026-12-22-dongzhi", "2026-12-22", "冬至", "dongzhi", 2000, 2000, "0.30,0.38,0.40,0.42"),
                ("2026-12-07-daxue", "2026-12-07", "大雪", "daxue", 1500, 2000, "0.28,0.35,0.44,0.44"),
                ("2026-11-22-xiaoxue", "2026-11-22", "小雪", "xiaoxue", 2400, 3200, "0.25,0.36,0.50,0.42"),
                ("2026-11-07-lidong", "2026-11-07", "立冬", "lidong", 1800, 1800, "0.32,0.40,0.36,0.40"),
            ]
            created: list[dict[str, Any]] = []
            for idx in range(max(1, args.count)):
                if idx < len(samples):
                    iid, dt, title, tkey, w, h, box_s = samples[idx]
                else:
                    d = date(2026, 11, 7) - timedelta(days=15 * (idx - len(samples) + 1))
                    iid = f"{d.isoformat()}-sample-{idx}"
                    dt, title, tkey, w, h, box_s = d.isoformat(), f"示例节气 {idx}", "", 1600, 1600, "0.3,0.38,0.4,0.4"
                raw_path = raw_dir / f"{iid}.png"
                generate_fixture(raw_path, w, h, seed=idx + 1, label=iid)
                box = parse_subject_box(box_s)
                reg = register_issue(
                    input_path=raw_path,
                    issue_id=iid,
                    date_str=dt,
                    title=title,
                    term_key=tkey or None,
                    box=box,
                    source_credit="合成测试占位图（非官方）",
                    private_dir=priv,
                    revise=True,
                )
                created.append(reg)
            return EXIT_OK, _make_payload(cmd, EXIT_OK, data={"created": created})

        return EXIT_ARG_ERROR, _make_payload(cmd, EXIT_ARG_ERROR, errors=[f"Unknown command: {cmd}"])

    except ConflictError as exc:
        return EXIT_CONFLICT, _make_payload(cmd, EXIT_CONFLICT, errors=[str(exc)])
    except ValueError as exc:
        return EXIT_ARG_ERROR, _make_payload(cmd, EXIT_ARG_ERROR, errors=[str(exc)])
    except (FileNotFoundError, OSError) as exc:
        return EXIT_IO_ERROR, _make_payload(cmd, EXIT_IO_ERROR, errors=[str(exc)])
    except Exception as exc:
        return EXIT_VALIDATION_ERROR, _make_payload(cmd, EXIT_VALIDATION_ERROR, errors=[str(exc)])


def main() -> None:
    code, payload = run_cli(sys.argv[1:])
    print(json.dumps(payload, ensure_ascii=False, indent=2))
    sys.exit(code)


if __name__ == "__main__":
    main()

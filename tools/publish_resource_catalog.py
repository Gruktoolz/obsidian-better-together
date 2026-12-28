#!/usr/bin/env python3
"""Publish prepared resources to R2: immutable ZIP first, conditional catalog last.

Run with: uv run --with boto3 python tools/publish_resource_catalog.py --help
Credentials stay outside source and the APK. Do not publish .local credentials.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess


def public_hash(url):
    digest = hashlib.sha256()
    # Use the same public route clients receive, independently of the S3 upload.
    # curl works with R2's public endpoint where urllib can receive an edge 403.
    process = subprocess.Popen(["curl", "--fail", "--silent", "--show-error", "--location",
                                "--connect-timeout", "20", "--max-time", "300", url],
                               stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    with process.stdout as stream:
        while chunk := stream.read(1024 * 1024):
            digest.update(chunk)
    error = process.stderr.read()
    if process.wait() != 0:
        raise RuntimeError("Public ZIP verification failed: " + error.decode().strip())
    return digest.hexdigest()


def publish(directory, expected_catalog, credentials, public_base):
    import boto3
    from boto3.s3.transfer import TransferConfig
    from botocore.config import Config
    from botocore.exceptions import ClientError

    if credentials.stat().st_mode & 0o077:
        raise ValueError("Credential file must be private (0600)")
    auth = json.loads(credentials.read_text())
    client = boto3.client("s3", endpoint_url=auth["endpoint"], region_name="auto",
                          aws_access_key_id=auth["accessKeyId"], aws_secret_access_key=auth["secretAccessKey"],
                          config=Config(signature_version="s3v4", retries={"max_attempts": 4},
                                        request_checksum_calculation="when_required",
                                        response_checksum_validation="when_required"))
    bucket = auth["bucket"]
    current = client.get_object(Bucket=bucket, Key="resources.json")
    current_json = json.loads(current["Body"].read())
    target_bytes = (directory / "resources.json").read_bytes()
    target = json.loads(target_bytes)
    if current_json == target:
        print("Catalog already published")
        return
    if current_json != json.loads(expected_catalog.read_text()):
        raise ValueError("Remote catalog changed; prepare again instead of overwriting another publication")
    for field in ("schema", "minecraft", "version", "file", "size", "sha256"):
        if target[field] != current_json[field]:
            raise ValueError("Legacy catalog fields must remain unchanged for old APKs")
    for entry in target["bundles"]:
        key = entry["file"]
        if not re.fullmatch(r"resources/[A-Za-z0-9._-]{1,128}\.zip", key):
            raise ValueError("Invalid ZIP path")
        path = directory / key
        if path.is_file():
            with path.open("rb") as stream:
                if hashlib.file_digest(stream, "sha256").hexdigest() != entry["sha256"]:
                    raise ValueError("Local ZIP differs from the catalog")
            if path.stat().st_size != entry["size"]:
                raise ValueError("Local ZIP size differs from the catalog")
            try:
                head = client.head_object(Bucket=bucket, Key=key)
            except ClientError as error:
                if error.response["Error"]["Code"] not in ("404", "NoSuchKey", "NotFound"):
                    raise
                print("Uploading immutable ZIP:", key, flush=True)
                client.upload_file(str(path), bucket, key,
                                   ExtraArgs={"ContentType": "application/zip",
                                              "CacheControl": "public, max-age=31536000, immutable",
                                              "Metadata": {"sha256": entry["sha256"]}},
                                   Config=TransferConfig(multipart_threshold=8 * 1024 * 1024,
                                                         multipart_chunksize=16 * 1024 * 1024,
                                                         max_concurrency=3))
                head = client.head_object(Bucket=bucket, Key=key)
            if head["ContentLength"] != entry["size"]:
                raise ValueError("Remote ZIP size differs")
            if public_hash(public_base.rstrip("/") + "/" + key) != entry["sha256"]:
                raise ValueError("Public download SHA-256 differs; catalog was not updated")
            print("Public ZIP verified:", entry["sha256"], flush=True)
        else:
            head = client.head_object(Bucket=bucket, Key=key)
            if head["ContentLength"] != entry["size"]:
                raise ValueError("An existing catalog entry has no matching remote ZIP")
    # If another publisher writes while the ZIP is uploading, do not discard their changes.
    client.put_object(Bucket=bucket, Key="resources.json", Body=target_bytes,
                      ContentType="application/json; charset=utf-8", CacheControl="no-cache",
                      IfMatch=current["ETag"])
    response = subprocess.check_output(["curl", "--fail", "--silent", "--show-error",
                                        "--connect-timeout", "20", "--max-time", "45",
                                        "-H", "Cache-Control: no-cache",
                                        public_base.rstrip("/") + "/resources.json"])
    if json.loads(response) != target:
        raise ValueError("Catalog uploaded, but public cache has not reflected it yet")
    print("Published and verified catalog; legacy ZIP and root remain unchanged", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--expected-catalog", required=True, type=Path)
    parser.add_argument("--credentials", required=True, type=Path)
    parser.add_argument("--public-base", required=True)
    arguments = parser.parse_args()
    publish(arguments.directory, arguments.expected_catalog, arguments.credentials, arguments.public_base)

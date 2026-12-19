create table public.terra_cloud_manifest (
  id text primary key check (id = 'catalog'),
  schema_version integer not null check (schema_version = 1),
  catalog_version bigint not null check (catalog_version >= 0),
  enabled boolean not null default false,
  packs jsonb not null default '[]'::jsonb check (jsonb_typeof(packs)='array' and jsonb_array_length(packs)<=250),
  updated_at timestamptz not null default now(),
  check (not enabled or catalog_version > 0),
  check (enabled or packs = '[]'::jsonb)
);
create table public.terra_cloud_pack_payload (
  catalog_version bigint not null check(catalog_version > 0),
  pack_id uuid not null,
  payload jsonb not null check(jsonb_typeof(payload)='object' and octet_length(payload::text)<=1000000),
  primary key(catalog_version,pack_id)
);
alter table public.terra_cloud_manifest enable row level security;
alter table public.terra_cloud_pack_payload enable row level security;
revoke all on public.terra_cloud_manifest,public.terra_cloud_pack_payload from public,anon,authenticated;
grant select on public.terra_cloud_manifest,public.terra_cloud_pack_payload to anon,authenticated;
create policy catalog_manifest_read on public.terra_cloud_manifest for select to anon,authenticated using(id='catalog');
create policy catalog_payload_read on public.terra_cloud_pack_payload for select to anon,authenticated using (
  exists (select 1 from public.terra_cloud_manifest m where m.id='catalog' and m.enabled and m.catalog_version=terra_cloud_pack_payload.catalog_version
      and m.packs @> jsonb_build_array(jsonb_build_object('id',terra_cloud_pack_payload.pack_id::text)))
);
insert into public.terra_cloud_manifest(id,schema_version,catalog_version,enabled,packs) values('catalog',1,0,false,'[]');
comment on table public.terra_cloud_manifest is 'Read-only mobile manifest: disabled by default. External distribution must be explicitly approved; no private catalog rows are exposed.';
comment on table public.terra_cloud_pack_payload is 'Versioned release snapshots only, never live editorial data. Visible only if listed in enabled current manifest.';
notify pgrst, 'reload schema';
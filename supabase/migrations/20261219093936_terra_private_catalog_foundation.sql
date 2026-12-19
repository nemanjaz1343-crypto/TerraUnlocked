
create schema terra_catalog;
revoke all on schema terra_catalog from public, anon, authenticated;
comment on schema terra_catalog is 'Private editorial catalog for TERRA Cloud; not an exposed Data API schema.';

create table terra_catalog.countries (
  code text primary key check (code ~ '^[A-Z]{2}$'),
  name text not null check (length(trim(name)) > 0),
  description text not null default '',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create table terra_catalog.regions (
  country_code text not null references terra_catalog.countries(code),
  slug text not null check (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
  name text not null check (length(trim(name)) > 0),
  primary key(country_code, slug)
);
create table terra_catalog.categories (
  slug text primary key check (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
  name text not null,
  display_order integer not null unique check(display_order >= 0)
);
create table terra_catalog.destinations (
  id uuid primary key default gen_random_uuid(),
  country_code text not null references terra_catalog.countries(code),
  region_slug text,
  slug text not null check (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
  name text not null check(length(trim(name)) > 0),
  description text not null default '',
  category_slug text not null references terra_catalog.categories(slug),
  latitude double precision not null check(latitude between -90 and 90),
  longitude double precision not null check(longitude between -180 and 180),
  minimum_zoom numeric(4,1) not null default 10 check(minimum_zoom between 0 and 24),
  priority smallint not null default 50 check(priority between 0 and 100),
  access_notes text not null default '',
  source_url text check(source_url is null or source_url ~ '^https://'),
  source_license text,
  attribution text,
  verified_at timestamptz,
  status text not null default 'draft' check(status in ('draft','review','approved','archived')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique(country_code, slug),
  unique(country_code, id),
  foreign key(country_code, region_slug) references terra_catalog.regions(country_code, slug),
  check(status <> 'approved' or (source_url is not null and nullif(trim(source_license),'') is not null and verified_at is not null))
);
create index destinations_category_idx on terra_catalog.destinations(category_slug);
create index destinations_region_idx on terra_catalog.destinations(country_code, region_slug);
create index destinations_zoom_priority_idx on terra_catalog.destinations(country_code, status, minimum_zoom, priority desc);
create table terra_catalog.experiences (
  id uuid primary key default gen_random_uuid(),
  country_code text not null references terra_catalog.countries(code),
  region_slug text,
  slug text not null check(slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
  name text not null check(length(trim(name)) > 0),
  description text not null default '',
  category_slug text not null references terra_catalog.categories(slug),
  status text not null default 'draft' check(status in ('draft','review','approved','archived')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique(country_code,slug),
  unique(country_code,id),
  foreign key(country_code,region_slug) references terra_catalog.regions(country_code,slug)
);
create index experiences_category_idx on terra_catalog.experiences(category_slug);
create index experiences_region_idx on terra_catalog.experiences(country_code,region_slug);
create table terra_catalog.experience_objectives (
  country_code text not null,
  experience_id uuid not null,
  destination_id uuid not null,
  position integer not null check(position >= 0),
  required boolean not null default true,
  notes text not null default '',
  primary key(experience_id,destination_id),
  unique(experience_id,position),
  foreign key(country_code,experience_id) references terra_catalog.experiences(country_code,id) on delete cascade,
  foreign key(country_code,destination_id) references terra_catalog.destinations(country_code,id)
);
create index objectives_experience_idx on terra_catalog.experience_objectives(country_code,experience_id);
create index objectives_destination_idx on terra_catalog.experience_objectives(country_code,destination_id);
create table terra_catalog.packs (
  id uuid primary key default gen_random_uuid(),
  country_code text not null references terra_catalog.countries(code),
  region_slug text,
  slug text not null check(slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
  name text not null check(length(trim(name)) > 0),
  description text not null default '',
  status text not null default 'draft' check(status in ('draft','review','approved','archived')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique(country_code,slug),
  unique(country_code,id),
  foreign key(country_code,region_slug) references terra_catalog.regions(country_code,slug)
);
create index packs_region_idx on terra_catalog.packs(country_code,region_slug);
create table terra_catalog.pack_experiences (
  country_code text not null,
  pack_id uuid not null,
  experience_id uuid not null,
  position integer not null check(position >= 0),
  primary key(pack_id,experience_id),
  unique(pack_id,position),
  foreign key(country_code,pack_id) references terra_catalog.packs(country_code,id) on delete cascade,
  foreign key(country_code,experience_id) references terra_catalog.experiences(country_code,id)
);
create index pack_experiences_pack_idx on terra_catalog.pack_experiences(country_code,pack_id);
create index pack_experiences_experience_idx on terra_catalog.pack_experiences(country_code,experience_id);
create table terra_catalog.destination_media (
  id uuid primary key default gen_random_uuid(),
  destination_id uuid not null references terra_catalog.destinations(id) on delete cascade,
  storage_path text not null check(length(trim(storage_path))>0),
  alt_text text not null default '',
  source_url text not null check(source_url ~ '^https://'),
  license text not null check(length(trim(license)) > 0),
  attribution text not null default '',
  position integer not null default 0 check(position >= 0),
  unique(destination_id,position)
);
create table terra_catalog.catalog_releases (
  version bigint generated always as identity primary key,
  schema_version integer not null default 1 check(schema_version >=1),
  status text not null default 'draft' check(status in ('draft','validated','retired')),
  created_at timestamptz not null default now(),
  notes text not null default ''
);
create table terra_catalog.release_packs (
  release_version bigint not null references terra_catalog.catalog_releases(version),
  pack_id uuid not null references terra_catalog.packs(id),
  payload jsonb not null check(jsonb_typeof(payload)='object'),
  primary key(release_version,pack_id)
);
create index release_packs_pack_idx on terra_catalog.release_packs(pack_id);

create function terra_catalog.touch_updated_at() returns trigger
language plpgsql security invoker set search_path = '' as $$
begin
  new.updated_at = pg_catalog.now();
  return new;
end;
$$;
revoke all on function terra_catalog.touch_updated_at() from public, anon, authenticated;
create trigger countries_touch before update on terra_catalog.countries for each row execute function terra_catalog.touch_updated_at();
create trigger destinations_touch before update on terra_catalog.destinations for each row execute function terra_catalog.touch_updated_at();
create trigger experiences_touch before update on terra_catalog.experiences for each row execute function terra_catalog.touch_updated_at();
create trigger packs_touch before update on terra_catalog.packs for each row execute function terra_catalog.touch_updated_at();

do $$
declare t text;
begin
  foreach t in array array['countries','regions','categories','destinations','experiences','experience_objectives','packs','pack_experiences','destination_media','catalog_releases','release_packs'] loop
    execute format('alter table terra_catalog.%I enable row level security', t);
  end loop;
end;
$$;
revoke all on all tables in schema terra_catalog from public, anon, authenticated;
revoke all on all sequences in schema terra_catalog from public, anon, authenticated;
alter default privileges in schema terra_catalog revoke all on tables from public, anon, authenticated;
alter default privileges in schema terra_catalog revoke all on sequences from public, anon, authenticated;
alter default privileges in schema terra_catalog revoke execute on functions from public, anon, authenticated;

insert into terra_catalog.categories(slug,name,display_order) values
('nature','Nature',1), ('heritage','Heritage',2), ('architecture','Architecture',3),
('coast-water','Coast & Water',4), ('adventure','Adventure',5), ('local-culture','Local Culture',6),
('viewpoints','Viewpoints',7), ('hidden-gems','Hidden Gems',8);
insert into terra_catalog.countries(code,name) values ('AE','United Arab Emirates'), ('RS','Serbia'), ('JP','Japan'), ('IT','Italy');
insert into terra_catalog.packs(country_code,slug,name) values
('AE','discover-uae','Explore UAE'),('RS','discover-serbia','Discover Serbia'),('JP','discover-japan','Discover Japan'),('IT','discover-italy','Discover Italy');
comment on table terra_catalog.catalog_releases is 'Private staging for versioned snapshots; no external publication endpoint is enabled.';

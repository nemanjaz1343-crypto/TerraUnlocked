create view public.terra_studio_preview_payload with (security_invoker=true) as
with eligible as (
 select d.* from terra_catalog.destinations d
 where d.status <> 'archived' and d.source_url ~ '^https://' and coalesce(d.source_license,'') <> ''
), links as (
 select p.id pack_id, p.country_code, e.id experience_id, e.name experience_name, e.description experience_description, pe.position experience_position, eo.position destination_position, eo.required, d.id destination_id
 from terra_catalog.packs p join terra_catalog.pack_experiences pe on pe.pack_id=p.id
 join terra_catalog.experiences e on e.id=pe.experience_id and e.status <> 'archived'
 join terra_catalog.experience_objectives eo on eo.experience_id=e.id
 join eligible d on d.id=eo.destination_id
 where p.status <> 'archived'
), dl as (
 select distinct pack_id,destination_id from links
), dests as (
 select dl.pack_id, jsonb_agg(jsonb_build_object('id',d.id,'name',left(d.name,160),'category_slug',d.category_slug,'latitude',d.latitude,'longitude',d.longitude,'description',left(concat('PRIVATE PREVIEW — check visiting access and entry point. ',d.description,' ',d.access_notes),1000),'source_url',d.source_url,'source_license',d.source_license,'attribution',coalesce(d.attribution,''),'minimum_zoom',d.minimum_zoom) order by d.priority desc,d.name) destinations
 from dl join eligible d on d.id=dl.destination_id group by dl.pack_id
), exp as (
 select pack_id,experience_id,experience_name,experience_description,experience_position,
 coalesce(jsonb_agg(destination_id order by destination_position) filter (where required),'[]'::jsonb) destination_ids
 from links group by pack_id,experience_id,experience_name,experience_description,experience_position
), exps as (
 select pack_id,jsonb_agg(jsonb_build_object('id',experience_id,'name',left(experience_name,160),'description',left(experience_description,1000),'destination_ids',destination_ids) order by experience_position) experiences
 from exp group by pack_id
)
select p.id pack_id, r.revision catalog_version,
 jsonb_build_object('id',p.id,'country_code',p.country_code,'name',left(p.name,120),'description',left(p.description,600),'objective_count',jsonb_array_length(d.destinations)) info,
 jsonb_build_object('id',p.id,'country_code',p.country_code,'destinations',d.destinations,'experiences',x.experiences) payload
from terra_catalog.packs p join dests d on p.id=d.pack_id join exps x on x.pack_id=p.id
cross join terra_catalog.studio_revision r
where p.status <> 'archived' and (select terra_catalog.is_studio_admin());
revoke all on public.terra_studio_preview_payload from public,anon,authenticated;
grant select on public.terra_studio_preview_payload to authenticated;
create view public.terra_studio_preview_manifest with (security_invoker=true) as
select 1 schema_version,r.revision catalog_version,true enabled,coalesce((select jsonb_agg(p.info order by p.info->>'country_code',p.info->>'name') from public.terra_studio_preview_payload p),'[]'::jsonb) packs
from terra_catalog.studio_revision r where (select terra_catalog.is_studio_admin());
revoke all on public.terra_studio_preview_manifest from public,anon,authenticated;
grant select on public.terra_studio_preview_manifest to authenticated;
create table public.terra_private_updates(
 id text primary key check(id='android'),
 version_code integer not null check(version_code>0),
 version_name text not null check(version_name ~ '^[0-9]+\.[0-9]+\.[0-9]+$'),
 library_file_id text not null check(library_file_id ~ '^libfile_[A-Za-z0-9_-]+$'),
 updated_at timestamptz not null default now()
);
alter table public.terra_private_updates enable row level security;
revoke all on public.terra_private_updates from public,anon,authenticated;
grant select on public.terra_private_updates to authenticated;
create policy private_update_read on public.terra_private_updates for select to authenticated using ((select terra_catalog.is_studio_admin()));

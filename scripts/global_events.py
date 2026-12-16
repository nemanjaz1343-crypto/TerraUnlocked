import os, json, urllib.request, urllib.parse, datetime, pathlib
key=os.environ.get("TICKETMASTER_API_KEY")
if not key:
    raise SystemExit("Configure TICKETMASTER_API_KEY repository secret")
now=datetime.datetime.now(datetime.timezone.utc)
fmt=lambda d:d.strftime("%Y-%m-%dT%H:%M:%SZ")
cities=[("London",51.5074,-0.1278),("New York",40.7128,-74.006),("Paris",48.8566,2.3522),("Berlin",52.52,13.405),("Dubai",25.2048,55.2708),("Sydney",-33.8688,151.2093),("Toronto",43.6532,-79.3832),("Los Angeles",34.0522,-118.2437),("Amsterdam",52.3676,4.9041),("Madrid",40.4168,-3.7038),("Singapore",1.3521,103.8198),("Tokyo",35.6762,139.6503),("Belgrade",44.7866,20.4489)]
out={}
for city,lat,lon in cities:
    params=dict(apikey=key,latlong=f"{lat},{lon}",radius=40,unit="km",size=100,sort="date,asc",startDateTime=fmt(now-datetime.timedelta(days=1)),endDateTime=fmt(now+datetime.timedelta(days=7)))
    with urllib.request.urlopen("https://app.ticketmaster.com/discovery/v2/events.json?"+urllib.parse.urlencode(params),timeout=30) as response:
        data=json.load(response)
    for e in data.get("_embedded",{}).get("events",[]):
        try:
            dates=e["dates"]; start=dates["start"]["dateTime"]
            if dates.get("status",{}).get("code") in ("cancelled","postponed","rescheduled"): continue
            st=datetime.datetime.fromisoformat(start.replace("Z","+00:00"))
            end=dates.get("end",{}).get("dateTime") or fmt(st+datetime.timedelta(hours=6))
            v=e["_embedded"]["venues"][0]; pos=v["location"]
            cl=(e.get("classifications") or [{}])[0]
            genre=cl.get("genre",{}).get("name","Not announced")
            segment=cl.get("segment",{}).get("name","")
            title=e["name"]; t=(title+" "+genre).lower()
            category="EVENT_DJ" if any(x in t for x in ("dj ","electronic","techno","nightclub")) else "EVENT_CONCERT" if segment=="Music" else "EVENT_OTHER"
            out[e["id"]]=dict(id=e["id"],title=title,category=category,lat=float(pos["latitude"]),lon=float(pos["longitude"]),start=start,expires=end,dateLabel=dates["start"].get("localDate","")+" "+dates["start"].get("localTime",""),venue=v["name"],price="Check ticket price",url=e["url"],source="Ticketmaster",genre=genre,zoneId=dates.get("timezone") or v.get("timezone") or "",estimatedEnd=not bool((dates.get("end") or {}).get("dateTime")))
        except (KeyError,ValueError,IndexError,TypeError): continue
path=pathlib.Path("feeds/global-events.json")
path.parent.mkdir(exist_ok=True)
path.write_text(json.dumps(dict(schema=1,revision=int(now.timestamp()),events=list(out.values())),ensure_ascii=False))

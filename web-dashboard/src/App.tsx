"use client"
import { useEffect, useMemo, useState } from 'react'
import type { FormEvent } from 'react'
import { Activity, ArrowUpRight, ChevronDown, CircleHelp, Clock3, Crosshair, Copy, KeyRound, Laptop, MapPin, Menu, MoreHorizontal, Plus, RefreshCw, Search, Shield, ShieldAlert, Smartphone, Watch, Wifi, X } from 'lucide-react'

type Device = { id: string; name: string; kind: 'PHONE'|'LAPTOP'|'WATCH'; status: 'ACTIVE'|'LOST'|'LOCKED'|'WIPED'; place: string; seen: string; battery: number|null; lat: number|null; lon: number|null }
type Session = { access_token: string; refresh_token: string; email: string }
type ProjectConfig = { url: string; key: string }
const configStorageKey = "pum-guard-project-config"
const primaryOwnerEmail = "pumtechs@gmail.com"
const primaryProjectUrl = "https://fobftebisnjjtjyjxrlm.supabase.co"
const environmentUrl = (process.env.NEXT_PUBLIC_SUPABASE_URL as string | undefined)?.replace(/\/$/, "")
const environmentKey = process.env.NEXT_PUBLIC_SUPABASE_ANON_KEY as string | undefined
const environmentConfig = environmentUrl && environmentKey && !environmentUrl.includes("YOUR_PROJECT") ? { url: environmentUrl, key: environmentKey } : null
function readProjectConfig(): ProjectConfig | null {
  if (environmentUrl && environmentKey && !environmentUrl.includes("YOUR_PROJECT")) return { url: environmentUrl, key: environmentKey }
  try {
    const raw = localStorage.getItem(configStorageKey)
    if (!raw) return null
    const parsed = JSON.parse(raw) as Partial<ProjectConfig>
    return parsed.url && parsed.key ? { url: parsed.url.replace(/\/$/, ""), key: parsed.key } : null
  } catch { return null }
}
function timeAgo(value?: string) {
  if (!value) return 'No check-in'
  const minutes = Math.max(0, Math.floor((Date.now() - Date.parse(value)) / 60000))
  return minutes < 1 ? 'Just now' : minutes < 60 ? `${minutes} min ago` : minutes < 1440 ? `${Math.floor(minutes / 60)} hr ago` : `${Math.floor(minutes / 1440)} days ago`
}
async function authRequest(config: ProjectConfig, email: string, password: string, create: boolean): Promise<Session> {
  const endpoint = create ? "signup" : "token?grant_type=password"
  const response = await fetch(config.url + "/auth/v1/" + endpoint, {
    method: "POST",
    headers: { apikey: config.key, "Content-Type": "application/json" },
    body: JSON.stringify({ email, password }),
  })
  const data = await response.json()
  if (!response.ok) throw new Error(data.msg ?? data.message ?? "Authentication failed (" + response.status + ")")
  if (!data.access_token) throw new Error("Account created. Confirm your email, then sign in.")
  return { access_token: data.access_token, refresh_token: data.refresh_token, email: data.user?.email ?? email }
}
function ConfigurationGate({ onConfigured }: { onConfigured: (config: ProjectConfig) => void }) {
  const [url, setUrl] = useState(primaryProjectUrl)
  const [key, setKey] = useState("")
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState("")
  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError("")
    try {
      const projectUrl = url.trim().replace(/\/$/, "")
      const parsed = new URL(projectUrl)
      if (parsed.protocol !== "https:" && !(parsed.protocol === "http:" && ["localhost", "127.0.0.1"].includes(parsed.hostname))) {
        throw new Error("Use HTTPS for Supabase. HTTP is allowed only for localhost.")
      }
      const publicKey = key.trim()
      if (!publicKey) throw new Error("Enter your public anon or publishable key.")
      const response = await fetch(projectUrl + "/auth/v1/settings", { headers: { apikey: publicKey } })
      if (!response.ok) throw new Error("Supabase connection failed (" + response.status + "). Check the project URL and public key.")
      const config = { url: projectUrl, key: publicKey }
      localStorage.setItem(configStorageKey, JSON.stringify(config))
      onConfigured(config)
    } catch (cause) { setError(cause instanceof Error ? cause.message : "Could not connect to Supabase.") }
    finally { setBusy(false) }
  }
  return <main className="setup-page"><section className="setup-card">
    <img className="setup-logo" src="/pumtechs-logo.svg" alt="PUM TECHS - software, engineering and innovation" />
    <header className="setup-brand"><div className="brand"><img className="brand-mark-image" src="/pumtechs-mark.svg" alt="" /><span className="brand-name">PUM <b>TECHS</b><i>GUARD</i></span></div><span className="setup-kicker">DEVICE SECURITY PLATFORM</span></header>
    <div className="setup-rule" /><p className="eyebrow">CLOUD CONNECTION</p>
    <h1>Connect your PUM-GUARD system</h1>
    <p className="setup-copy">Connect the Supabase project that stores your owner accounts, protected devices, sightings, and lock commands. Apply backend/schema.sql and deploy the relay-sighting function before using the system.</p>
    <form className="setup-form" onSubmit={submit}>
      <label>Supabase project URL<input type="url" required autoComplete="url" placeholder="https://your-project.supabase.co" value={url} onChange={event => setUrl(event.target.value)} /></label>
      <label>Public anon or publishable key<input type="password" required autoComplete="off" placeholder="Paste the public project key" value={key} onChange={event => setKey(event.target.value)} /></label>
      {error && <div className="auth-error" role="alert">{error}</div>}
      <button className="button primary setup-submit" disabled={busy}>{busy ? "Connecting..." : "Connect project"}</button>
    </form>
    <div className="setup-security"><Shield size={16} /><p>Use only the public anon or publishable key. Never enter a service-role key. The project connection is checked before continuing.</p></div>
    <div className="setup-foot"><span>PUM TECHS</span><span>Protected by Supabase row-level security</span></div>
  </section></main>
}
function AuthGate({ config, onSession }: { config: ProjectConfig; onSession: (session: Session) => void }) {
  const [email, setEmail] = useState(primaryOwnerEmail)
  const [password, setPassword] = useState("")
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState("")
  const [create, setCreate] = useState(false)
  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError("")
    try {
      const next = await authRequest(config, email, password, create)
      sessionStorage.setItem("pum-guard-session", JSON.stringify(next))
      onSession(next)
    } catch (cause) { setError(cause instanceof Error ? cause.message : "Authentication failed.") }
    finally { setBusy(false) }
  }
  return <main className="auth-page"><form className="auth-card" onSubmit={submit}>
    <div className="brand"><img className="brand-mark-image" src="/pumtechs-mark.svg" alt="" /><span className="brand-name">PUM <b>TECHS</b><i>GUARD</i></span></div>
    <p className="eyebrow">OWNER ACCESS</p><h1>{create ? "Create your owner account" : "Sign in to PUM-GUARD"}</h1>
    <p>Access devices registered to your PUM TECHS owner account.</p>
    <label>Email<input type="email" autoComplete="email" required value={email} onChange={event => setEmail(event.target.value)} /></label>
    <label>Password<input type="password" autoComplete={create ? "new-password" : "current-password"} required minLength={8} value={password} onChange={event => setPassword(event.target.value)} /></label>
    {error && <div className="auth-error" role="alert">{error}</div>}
    <button className="button primary auth-submit" disabled={busy}>{busy ? "Please wait..." : create ? "Create account" : "Sign in"}</button>
    <button type="button" className="auth-toggle" onClick={() => { setCreate(!create); setError("") }}>{create ? "Already registered? Sign in" : "Create an owner account"}</button>
    <small>Authentication and device data come from your connected Supabase project.</small>
  </form></main>
}
async function ownerFetch(config: ProjectConfig, session: Session, path: string, init: RequestInit = {}): Promise<Response> {
  const headers = new Headers(init.headers)
  headers.set("apikey", config.key)
  headers.set("Authorization", "Bearer " + session.access_token)
  if (init.body) headers.set("Content-Type", "application/json")
  let response = await fetch(config.url + path, { ...init, headers })
  if (response.status === 401 && session.refresh_token) {
    const refreshed = await fetch(config.url + "/auth/v1/token?grant_type=refresh_token", {
      method: "POST", headers: { apikey: config.key, "Content-Type": "application/json" },
      body: JSON.stringify({ refresh_token: session.refresh_token }),
    })
    if (refreshed.ok) {
      const data = await refreshed.json()
      const next = { access_token: data.access_token, refresh_token: data.refresh_token, email: session.email }
      sessionStorage.setItem("pum-guard-session", JSON.stringify(next))
      window.dispatchEvent(new CustomEvent("pum-guard-session", { detail: next }))
      headers.set("Authorization", "Bearer " + next.access_token)
      response = await fetch(config.url + path, { ...init, headers })
    }
  }
  return response
}
function mapEmbed(latitude:number,longitude:number) {
  const south=Math.max(-85,latitude-0.025),north=Math.min(85,latitude+0.025)
  const west=Math.max(-180,longitude-0.035),east=Math.min(180,longitude+0.035)
  return `https://www.openstreetmap.org/export/embed.html?bbox=${west},${south},${east},${north}&layer=mapnik&marker=${latitude},${longitude}`
}
function freshBeaconToken() {
  const bytes=crypto.getRandomValues(new Uint8Array(16))
  return Array.from(bytes,b=>b.toString(16).padStart(2,'0')).join('')
}
async function beaconDigest(token:string) {
  const bytes=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(token))
  return Array.from(new Uint8Array(bytes),b=>b.toString(16).padStart(2,'0')).join('')
}
function App() {
  const [session,setSession] = useState<Session|null>(null)
  const [hydrated,setHydrated] = useState(false)
  const [config,setConfig] = useState<ProjectConfig | null>(environmentConfig)
  useEffect(()=>{
    const listener=(event:Event)=>setSession((event as CustomEvent<Session>).detail)
    window.addEventListener("pum-guard-session",listener)
    try {
      const raw=sessionStorage.getItem('pum-guard-session')
      if(raw) setSession(JSON.parse(raw) as Session)
    } catch {}
    if(!environmentConfig) setConfig(readProjectConfig())
    setHydrated(true)
    return ()=>window.removeEventListener("pum-guard-session",listener)
  },[])
  const [devices,setDevices] = useState<Device[]>([])
  const [selected,setSelected] = useState('')
  const [query,setQuery] = useState(''); const [notice,setNotice] = useState(''); const [mobileNav,setMobileNav] = useState(false); const [loading,setLoading] = useState(Boolean(config))
  const [reload,setReload] = useState(0)
  const [smsSecret,setSmsSecret] = useState("")
  const [smsCommand,setSmsCommand] = useState("")
  const [smsError,setSmsError] = useState("")
  const [smsCopied,setSmsCopied] = useState(false)
  const configured = Boolean(config)
  const accountName = session?.email ?? 'Owner'
  useEffect(()=>{
    if (!config || !session) { setLoading(false); return }
    let cancelled=false
    async function load() {
      try {
        const response=await ownerFetch(config!,session!,`/rest/v1/devices?select=id,device_name,device_type,status,last_seen_at&order=created_at.desc`)
        if (!response.ok) throw new Error(`Could not load devices (${response.status})`)
        const rows=await response.json() as Array<Record<string,unknown>>
        const ids=rows.map(row=>String(row.id))
        const latest=new Map<string,Record<string,unknown>>()
        if (ids.length) {
          const sightings=await ownerFetch(config!,session!,`/rest/v1/sightings?device_id=in.(${ids.join(',')})&select=device_id,latitude,longitude,accuracy_meters,battery_level,recorded_at&order=recorded_at.desc&limit=300`)
          if (sightings.ok) for (const row of await sightings.json() as Array<Record<string,unknown>>) if (!latest.has(String(row.device_id))) latest.set(String(row.device_id),row)
        }
        const next=rows.map(row=>{const sighting=latest.get(String(row.id));const lat=typeof sighting?.latitude==='number'?sighting.latitude:null;const lon=typeof sighting?.longitude==='number'?sighting.longitude:null;return {id:String(row.id),name:String(row.device_name),kind:(['PHONE','LAPTOP','WATCH'].includes(String(row.device_type))?String(row.device_type):'PHONE') as Device['kind'],status:(String(row.status) as Device['status']),place:lat===null||lon===null?'No location reported':`${lat.toFixed(4)}, ${lon.toFixed(4)}`,seen:timeAgo(String(sighting?.recorded_at??row.last_seen_at??'')),battery:typeof sighting?.battery_level==='number'?sighting.battery_level:null,lat,lon}})
        if (!cancelled) { setDevices(next); setSelected(current=>next.some(d=>d.id===current)?current:next[0]?.id??'') }
      } catch (error) { if (!cancelled) setNotice(error instanceof Error?error.message:'Could not load owner data.') }
      finally { if (!cancelled) setLoading(false) }
    }
    setLoading(true)
    void load(); const timer=window.setInterval(()=>void load(),60000); return ()=>{cancelled=true;window.clearInterval(timer)}
  },[session,config,reload])
  const filtered=useMemo(()=>devices.filter(d=>`${d.name} ${d.place} ${d.kind}`.toLowerCase().includes(query.toLowerCase())),[devices,query])
  const picked=devices.find(d=>d.id===selected)??devices[0]
  function signOut(){sessionStorage.removeItem('pum-guard-session');setSession(null);setDevices([]);setSelected('')}
  function openProjectSettings(){if(environmentUrl && environmentKey){setNotice("This deployment uses its configured Supabase project.");return}localStorage.removeItem(configStorageKey);sessionStorage.removeItem("pum-guard-session");setSession(null);setConfig(null)}
  async function sendCommand(device:Device,command:"LOCK"|"SOUND_ALARM"|"LOST_MESSAGE") {
    if (!config || !session) return
    try {
      let payload:Record<string,string> = {}
      if (command === "LOST_MESSAGE") {
        const oldTokens = await ownerFetch(config, session, "/rest/v1/ble_tokens?device_id=eq." + device.id, { method: "DELETE" })
        if (!oldTokens.ok) throw new Error("Could not rotate beacon (" + oldTokens.status + ")")
        const token = freshBeaconToken()
        const expires = new Date(Date.now() + 6 * 60 * 60 * 1000).toISOString()
        const tokenResponse = await ownerFetch(config, session, "/rest/v1/ble_tokens", {
          method: "POST", headers: { Prefer: "return=minimal" },
          body: JSON.stringify({ device_id: device.id, token_hash: await beaconDigest(token), expires_at: expires }),
        })
        if (!tokenResponse.ok) throw new Error("Could not register beacon (" + tokenResponse.status + ")")
        payload = { message: "This device has been marked lost by its owner.", lost_token: token, lost_token_expires_at: expires }
        const status = await ownerFetch(config, session, "/rest/v1/devices?id=eq." + device.id, {
          method: "PATCH", headers: { Prefer: "return=minimal" }, body: JSON.stringify({ status: "LOST" }),
        })
        if (!status.ok) throw new Error("Status update failed (" + status.status + ")")
      }
      const response = await ownerFetch(config, session, "/rest/v1/commands", {
        method: "POST", headers: { Prefer: "return=minimal" },
        body: JSON.stringify({ device_id: device.id, command_type: command, payload }),
      })
      if (!response.ok) throw new Error("Command was not queued (" + response.status + ")")
      if (command === "LOST_MESSAGE") {
        setDevices(current => current.map(row => row.id === device.id ? { ...row, status: "LOST" } : row))
      }
      setNotice(command === "LOCK" ? "Lock request queued for " + device.name + ". Its status changes after the device confirms it." : command.replace("_", " ") + " queued for " + device.name + ".")
    } catch (cause) {
      setNotice(cause instanceof Error ? cause.message : "Could not send the device command.")
    }
    window.setTimeout(() => setNotice(""), 5000)
  }
  async function generateOfflineSmsCommand() {
    const secret = smsSecret.trim()
    if (!secret) {
      setSmsError("Paste the SMS lock secret shown on the protected Android device.")
      return
    }
    try {
      const timestamp = Math.floor(Date.now() / 1000).toString()
      const key = await crypto.subtle.importKey(
        "raw",
        new TextEncoder().encode(secret),
        { name: "HMAC", hash: "SHA-256" },
        false,
        ["sign"],
      )
      const signature = new Uint8Array(await crypto.subtle.sign(
        "HMAC",
        key,
        new TextEncoder().encode("PUM-GUARD|LOCK|" + timestamp),
      ))
      const hex = Array.from(signature, byte => byte.toString(16).padStart(2, "0")).join("")
      setSmsCommand("PUM#LOCK#" + timestamp + "#" + hex)
      setSmsError("")
      setSmsCopied(false)
    } catch {
      setSmsError("Could not generate the signed lock command in this browser.")
    }
  }
  async function copyOfflineSmsCommand() {
    if (!smsCommand) return
    try {
      await navigator.clipboard.writeText(smsCommand)
      setSmsCopied(true)
      window.setTimeout(() => setSmsCopied(false), 2500)
    } catch {
      setSmsError("Clipboard access is unavailable. Select and copy the generated command.")
    }
  }  function addDevice(){setNotice('Install PUM-GUARD on the device and register it there using this owner account.');window.setTimeout(()=>setNotice(''),4500)}
  if (!hydrated) return <div className="loading-screen">Starting PUM-GUARD...</div>
  if (!config) return <ConfigurationGate onConfigured={setConfig}/>
  if (!session) return <AuthGate config={config} onSession={setSession}/>
  if (loading) return <div className="loading-screen">Loading your protected devices...</div>
  return <div className="shell">
    <aside className={`sidebar ${mobileNav?'open':''}`}>
      <div className="brand"><img className="brand-mark-image" src="/pumtechs-mark.svg" alt="" /><span className="brand-name">PUM <b>TECHS</b><i>GUARD</i></span><button className="mobile-close icon-btn" onClick={()=>setMobileNav(false)} aria-label="Close navigation"><X size={18}/></button></div>
      <div className="workspace"><div className="workspace-avatar">P</div><div><strong>Personal space</strong><small>Owner account</small></div><ChevronDown size={15} className="muted"/></div>
      <div className="nav-label">WORKSPACE</div>
      <nav><a className="nav-item active"><Crosshair size={17}/> Overview</a><a className="nav-item" onClick={()=>document.getElementById('devices')?.scrollIntoView({behavior:'smooth'})}><Smartphone size={17}/> My devices <span className="nav-count">{devices.length}</span></a><a className="nav-item" onClick={()=>document.getElementById('recent-sightings')?.scrollIntoView({behavior:'smooth'})}><Activity size={17}/> Sightings</a></nav>
      <div className="sidebar-foot"><div className="help-icon"><Shield size={16}/></div><div><strong>PUM-GUARD</strong><small>Owner-managed device security</small></div></div>
      <div className="profile"><div className="profile-avatar">{accountName.slice(0,2).toUpperCase()}</div><div><strong>{accountName}</strong><small>Owner account</small></div><MoreHorizontal size={18} className="muted"/></div>
    </aside>
    {mobileNav && <div className="scrim" onClick={()=>setMobileNav(false)}/>}
    <main className="main">
      <header className="topbar"><button className="icon-btn menu-btn" onClick={()=>setMobileNav(true)} aria-label="Open navigation"><Menu size={19}/></button><div className="breadcrumbs">Workspace <span>/</span> <b>Overview</b></div><div className="top-actions"><div className={`connection live`}><span/> {'Supabase owner session'}</div><button className="icon-btn notification" aria-label="Refresh devices" onClick={()=>setReload(value=>value+1)}><RefreshCw size={16}/></button><button className="button secondary" onClick={openProjectSettings}>Project</button><button className="button secondary" onClick={signOut}>Sign out</button></div></header>
      <div className="content">
        <section className="greeting"><div><div className="eyebrow">{new Date().toLocaleDateString(undefined, { weekday: "long", month: "long", day: "numeric", year: "numeric" }).toUpperCase()}</div><h1>Welcome, {accountName}</h1><p>Here's the latest on your protected devices.</p></div><button className="button secondary" onClick={addDevice}><Plus size={16}/> Add device</button></section>
        <section className="metrics">
          <div className="metric"><div className="metric-top"><span>PROTECTED DEVICES</span><div className="metric-icon green"><Shield size={16}/></div></div><div className="metric-number">{devices.length}<small> devices</small></div><div className="metric-note"><span className="trend"><ArrowUpRight size={13}/> Owner-scoped</span> across your account</div></div>
          <div className="metric"><div className="metric-top"><span>ACTIVE STATUS</span><div className="metric-icon blue"><Wifi size={16}/></div></div><div className="metric-number">{devices.filter(d=>d.status==='ACTIVE').length}<small> of {devices.length}</small></div><div className="metric-note">Based on the device-reported status</div></div>
          <div className="metric"><div className="metric-top"><span>NEEDS ATTENTION</span><div className="metric-icon amber"><ShieldAlert size={16}/></div></div><div className="metric-number">{devices.filter(d=>d.status!=='ACTIVE').length}<small> device</small></div><div className="metric-note">Review your recovery status</div></div>
          <div className="metric"><div className="metric-top"><span>LAST SIGHTING</span><div className="metric-icon violet"><MapPin size={16}/></div></div><div className="metric-number location-number">{picked?.place ?? "No location"}</div><div className="metric-note"><Clock3 size={13}/> {picked?.name ?? "No device"} - {picked?.seen ?? "No sighting"}</div></div>
        </section>
        <div className="section-heading"><div><h2>Device locations</h2><p>Recent check-ins from your devices</p></div><button className="text-button" onClick={()=>document.getElementById('devices')?.scrollIntoView({behavior:'smooth'})}>View all devices <ArrowUpRight size={15}/></button></div>
        <section className="map-layout">
          <div className="map-card"><div className="map-tools"><div className="map-title"><MapPin size={15}/> {picked?.place ?? "No location reported"}</div><button className="icon-btn" aria-label="Map options"><MoreHorizontal size={18}/></button></div><div className="map-art">{picked?.lat != null && picked.lon != null ? <iframe className="map-embed" title={`Approximate location of ${picked.name}`} src={mapEmbed(picked.lat,picked.lon)} loading="lazy" referrerPolicy="no-referrer"/> : <div className="map-empty">No location has been reported for this device yet.</div>}</div><div className="map-legend"><span><i className="legend-dot online"/> Online</span><span><i className="legend-dot warn"/> Attention</span><small>Map tiles from OpenStreetMap. The selected area is shared with the map provider.</small></div></div>
          <div className="sightings-card" id="recent-sightings"><div className="card-heading"><div><h3>Recent sightings</h3><p>Last reported locations</p></div><button className="icon-btn" aria-label="More sightings options"><MoreHorizontal size={18}/></button></div><div className="sighting-list">{devices.length ? devices.map(d=><button key={d.id} onClick={()=>setSelected(d.id)} className={`sighting ${selected===d.id?'selected':''}`}><div className={`device-icon ${d.kind.toLowerCase()}`}>{d.kind==='PHONE'?<Smartphone size={17}/>:d.kind==='LAPTOP'?<Laptop size={17}/>:<Watch size={17}/>}</div><div className="sighting-body"><div className="sighting-title"><strong>{d.name}</strong><span className={`status ${d.status.toLowerCase()}`}>{d.status==='ACTIVE'?'Online':d.status==='LOST'?'Lost mode':d.status==='WIPED'?'Unavailable':'Locked'}</span></div><div className="sighting-place"><MapPin size={12}/>{d.place}</div><div className="sighting-time"><Clock3 size={12}/>{d.seen}</div></div><ChevronDown size={15} className="sighting-arrow"/></button>) : <div className="empty">No sightings yet. Registered devices will report here.</div>}</div><button className="all-sightings" onClick={()=>document.getElementById('devices')?.scrollIntoView({behavior:'smooth'})}>All device activity <ArrowUpRight size={14}/></button></div>
        </section>
        <section id="devices" className="devices-section"><div className="section-heading device-head"><div><h2>Your devices</h2><p>Manage and protect each of your devices</p></div><div className="device-tools"><label className="search"><Search size={15}/><input value={query} onChange={e=>setQuery(e.target.value)} placeholder="Search devices"/></label><button className="button primary" onClick={addDevice}><Plus size={15}/> Add device</button></div></div>
          <div className="table-wrap"><table><thead><tr><th>DEVICE</th><th>STATUS</th><th>LAST LOCATION</th><th>LAST SEEN</th><th>BATTERY</th><th/></tr></thead><tbody>{filtered.map(d=><tr key={d.id}><td><div className="table-device"><div className={`device-icon ${d.kind.toLowerCase()}`}>{d.kind==='PHONE'?<Smartphone size={17}/>:d.kind==='LAPTOP'?<Laptop size={17}/>:<Watch size={17}/>}</div><div><strong>{d.name}</strong><small>{d.kind==='PHONE'?'Android phone':d.kind==='LAPTOP'?'Windows laptop':'Wear OS watch'}</small></div></div></td><td><span className={`status ${d.status.toLowerCase()}`}><i/> {d.status==='ACTIVE'?'Online':d.status==='LOST'?'Lost mode':d.status==='WIPED'?'Unavailable':'Locked'}</span></td><td><span className="location-cell"><MapPin size={13}/>{d.place}</span></td><td><span className="seen-cell"><Clock3 size={13}/>{d.seen}</span></td><td><span className={`battery ${d.battery!=null&&d.battery<35?'low':''}`}><span className="battery-track"><i style={{width:`${d.battery ?? 0}%`}}/></span>{d.battery == null ? "-" : `${d.battery}%`}</span></td><td><button className="row-more" aria-label={`Actions for ${d.name}`} onClick={()=>setSelected(d.id)}>...</button></td></tr>)}</tbody></table>{filtered.length===0&&<div className="empty">No devices match "{query}".</div>}</div>
        </section>
        <section className="quick-actions"><div className="quick-icon"><Shield size={18}/></div><div><strong>{picked ? 'Protect ' + picked.name : 'Protect a registered device'}</strong><p>Send a remote action to this device. Actions require device connectivity.</p></div><div className="action-buttons"><button className="button secondary" disabled={!picked} onClick={()=>picked && sendCommand(picked,'SOUND_ALARM')}>Sound alarm</button><button className="button secondary" disabled={!picked} onClick={()=>picked && sendCommand(picked,'LOST_MESSAGE')}>Mark lost and alert</button><button className="button danger" disabled={!picked} onClick={()=>picked && sendCommand(picked,'LOCK')}>Lock device</button></div></section>
        <section className="sms-generator border border-pum-blue/15 bg-white rounded-lg p-4 md:p-5">
          <div className="sms-heading">
            <div className="sms-icon"><KeyRound size={18}/></div>
            <div><h2>Offline SMS lock command</h2><p>Sign a LOCK command locally when the phone has no data connection.</p></div>
          </div>
          <div className="sms-disclosure">Paste the SMS lock secret from the protected Android device. The secret stays in this page memory and is never saved or sent to Supabase.</div>
          <label className="sms-label">Device SMS lock secret
            <input type="password" autoComplete="off" value={smsSecret} onChange={event=>setSmsSecret(event.target.value)} placeholder="Paste the secret from PUM-GUARD on Android"/>
          </label>
          <div className="sms-actions"><button className="button primary" onClick={generateOfflineSmsCommand}>Generate signed SMS</button><span>Valid for 10 minutes</span></div>
          {smsError && <div className="auth-error" role="alert">{smsError}</div>}
          {smsCommand && <div className="sms-result"><textarea aria-label="Signed SMS lock command" readOnly value={smsCommand}/><button className="button secondary" onClick={copyOfflineSmsCommand}><Copy size={14}/>{smsCopied ? "Copied" : "Copy command"}</button></div>}
        </section>
        <footer><span>c {new Date().getFullYear()} PUM TECHS � PUM-GUARD</span><span>Device protection, on your terms.</span><span>Supabase owner-scoped account</span></footer>
      </div>
    </main>
    {notice&&<div className="toast" role="status"><span className="toast-dot"/>{notice}<button onClick={()=>setNotice('')} aria-label="Dismiss"><X size={15}/></button></div>}
  </div>
}
export default App











const allowedOrigin=o=>o==="https://tinytoes-1sn.pages.dev"||(o.startsWith("https://")&&o.endsWith(".tinytoes-1sn.pages.dev"));
const json=(d,s=200,h={})=>new Response(JSON.stringify(d),{status:s,headers:{"Content-Type":"application/json; charset=utf-8",...h}});
const b64=b=>btoa(String.fromCharCode(...new Uint8Array(b))).replace(/\+/g,"-").replace(/\//g,"_").replace(/=+$/,"");
const un64=s=>Uint8Array.from(atob(s.replace(/-/g,"+").replace(/_/g,"/")),c=>c.charCodeAt(0));
const hex=b=>Array.from(new Uint8Array(b),x=>x.toString(16).padStart(2,"0")).join("");
async function sha(s){return hex(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(s)))}
async function hashPass(p,salt=crypto.getRandomValues(new Uint8Array(16))){const k=await crypto.subtle.importKey("raw",new TextEncoder().encode(p),"PBKDF2",false,["deriveBits"]);return b64(salt)+"."+b64(await crypto.subtle.deriveBits({name:"PBKDF2",salt,iterations:100000,hash:"SHA-256"},k,256))}
async function checkPass(p,stored){const a=String(stored||"").split(".");return a.length===2&&(await hashPass(p,un64(a[0]))).split(".")[1]===a[1]}
function cookie(req){const p=(req.headers.get("Cookie")||"").split(";").map(x=>x.trim()).find(x=>x.startsWith("tt_session="));return p?decodeURIComponent(p.slice(11)):""}
const setCookie=(v,age=604800)=>"tt_session="+encodeURIComponent(v)+"; Path=/; HttpOnly; Secure; SameSite=None; Max-Age="+age;
async function userFor(req,env){const t=cookie(req);if(!t)return null;return await env.DB.prepare("SELECT u.id,u.full_name,u.username,u.email,u.role,u.branch_id,u.active FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.token_hash=? AND s.expires_at>? AND u.active=1").bind(await sha(t),new Date().toISOString()).first()}
async function audit(env,u,b,a,t,id,d={}){await env.DB.prepare("INSERT INTO audit_logs (id,user_id,branch_id,action,entity_type,entity_id,details_json,created_at) VALUES (?,?,?,?,?,?,?,?)").bind(crypto.randomUUID(),u?.id||null,b||null,a,t||null,id||null,JSON.stringify(d),new Date().toISOString()).run()}
export default {async fetch(req,env){
 const origin=req.headers.get("Origin");
 if(origin&&!allowedOrigin(origin))return json({error:"Origin not allowed"},403);
 const cors={"Access-Control-Allow-Origin":origin||"https://tinytoes-1sn.pages.dev","Access-Control-Allow-Credentials":"true","Access-Control-Allow-Methods":"GET,POST,PATCH,DELETE,OPTIONS","Access-Control-Allow-Headers":"Content-Type,X-Setup-Key","Vary":"Origin"};
 if(req.method==="OPTIONS")return new Response(null,{status:204,headers:cors});
 const path=new URL(req.url).pathname,send=(d,s=200,h={})=>json(d,s,{...cors,...h});
 try{
  if(path==="/health"&&req.method==="GET"){const r=await env.DB.prepare("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name").all();return send({ok:true,service:"tinytoes-management-api",database:"connected",tables:r.results.map(x=>x.name)})}
  if(path==="/api/setup"&&req.method==="POST"){
   if(!env.SETUP_SECRET||req.headers.get("X-Setup-Key")!==env.SETUP_SECRET)return send({error:"Invalid setup key"},403);
   const c=await env.DB.prepare("SELECT COUNT(*) AS n FROM users").first();if(c.n!==0)return send({error:"Initial setup already completed"},409);
   const x=await req.json();if(!x.full_name||!x.username||!x.password||String(x.password).length<8)return send({error:"Full name, username and password of at least 8 characters required"},400);
   const id=crypto.randomUUID(),now=new Date().toISOString();
   await env.DB.prepare("INSERT INTO users (id,full_name,username,email,password_hash,role,branch_id,active,created_at,updated_at) VALUES (?,?,?,?,?,'owner',NULL,1,?,?)").bind(id,String(x.full_name).trim(),String(x.username).trim().toLowerCase(),x.email?String(x.email).trim().toLowerCase():null,await hashPass(String(x.password)),now,now).run();
   await audit(env,{id},null,"owner.initial_setup","user",id,{});return send({ok:true,message:"Owner account created. Sign in to continue."},201)
  }
  if(path==="/api/login"&&req.method==="POST"){
   const x=await req.json();if(!x.username||!x.password)return send({error:"Username and password required"},400);
   const u=await env.DB.prepare("SELECT id,full_name,username,email,password_hash,role,branch_id,active FROM users WHERE username=? COLLATE NOCASE").bind(String(x.username).trim()).first();
   if(!u||!u.active||!(await checkPass(String(x.password),u.password_hash)))return send({error:"Invalid username or password"},401);
   const t=b64(crypto.getRandomValues(new Uint8Array(32))),now=new Date(),exp=new Date(now.getTime()+7*86400000).toISOString();
   await env.DB.prepare("INSERT INTO sessions (id,user_id,token_hash,expires_at,created_at) VALUES (?,?,?,?,?)").bind(crypto.randomUUID(),u.id,await sha(t),exp,now.toISOString()).run();
   await audit(env,u,u.branch_id,"user.login","session",null,{});delete u.password_hash;return send({ok:true,user:u},200,{"Set-Cookie":setCookie(t)})
  }
  if(path==="/api/logout"&&req.method==="POST"){const t=cookie(req);if(t)await env.DB.prepare("DELETE FROM sessions WHERE token_hash=?").bind(await sha(t)).run();return send({ok:true},200,{"Set-Cookie":setCookie("",0)})}
  if(path==="/api/public/branches"&&req.method==="GET"){
   const r=await env.DB.prepare("SELECT id,name FROM branches WHERE status='active' ORDER BY name").all();
   return send({branches:r.results});
  }
  const u=await userFor(req,env);
  if(path==="/api/me"&&req.method==="GET")return u?send({user:u}):send({error:"Authentication required"},401);
  if(path==="/api/branches"&&req.method==="GET"){
   if(!u)return send({error:"Authentication required"},401);
   const r=(u.role==="owner"||u.role==="administrator")?await env.DB.prepare("SELECT id,name,address,phone,email,status,created_at,updated_at FROM branches ORDER BY name").all():await env.DB.prepare("SELECT id,name,address,phone,email,status,created_at,updated_at FROM branches WHERE id=? ORDER BY name").bind(u.branch_id).all();
   return send({branches:r.results})
  }
  if(path==="/api/branches"&&req.method==="POST"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const x=await req.json();if(!x.name||!String(x.name).trim())return send({error:"Branch name required"},400);
   const id=crypto.randomUUID(),now=new Date().toISOString();await env.DB.prepare("INSERT INTO branches (id,name,address,phone,email,status,created_at,updated_at) VALUES (?,?,?,?,?,'active',?,?)").bind(id,String(x.name).trim(),x.address||null,x.phone||null,x.email||null,now,now).run();
   await audit(env,u,id,"branch.created","branch",id,{name:x.name});return send({ok:true,branch:{id,name:String(x.name).trim(),address:x.address||null,phone:x.phone||null,email:x.email||null,status:"active"}},201)
  }
  const m=path.match(/^\/api\/branches\/([a-f0-9-]+)$/i);
  if(m&&req.method==="PATCH"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const id=m[1],x=await req.json(),old=await env.DB.prepare("SELECT id FROM branches WHERE id=?").bind(id).first();if(!old)return send({error:"Branch not found"},404);
   const keys=["name","address","phone","email","status"],sets=[],vals=[];for(const k of keys)if(Object.prototype.hasOwnProperty.call(x,k)){if(k==="status"&&!["active","inactive"].includes(x[k]))return send({error:"Invalid branch status"},400);sets.push(k+"=?");vals.push(x[k])}
   if(!sets.length)return send({error:"No supported fields supplied"},400);sets.push("updated_at=?");vals.push(new Date().toISOString(),id);
   await env.DB.prepare("UPDATE branches SET "+sets.join(",")+" WHERE id=?").bind(...vals).run();await audit(env,u,id,"branch.updated","branch",id,x);return send({ok:true})
  }

  if(path==="/api/users"&&req.method==="GET"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const r=await env.DB.prepare("SELECT id,full_name,username,email,role,branch_id,active,created_at,updated_at FROM users ORDER BY full_name").all();return send({users:r.results})
  }
  if(path==="/api/users"&&req.method==="POST"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const x=await req.json(),role=String(x.role||"cashier"),basic=["branch_manager","accountant","cashier"];
   if(!(u.role==="owner"&&role==="administrator")&&!basic.includes(role))return send({error:"You cannot assign that role"},403);
   if(!x.full_name||!x.username||!x.password||String(x.password).length<8)return send({error:"Name, username and password (at least 8 characters) are required"},400);
   const branchId=x.branch_id||null;if(!["owner","administrator"].includes(role)&&!branchId)return send({error:"Select a branch for this account"},400);
   if(branchId){const br=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(branchId).first();if(!br)return send({error:"Selected branch is unavailable"},400)}
   const id=crypto.randomUUID(),now=new Date().toISOString();
   await env.DB.prepare("INSERT INTO users (id,full_name,username,email,password_hash,role,branch_id,active,created_at,updated_at) VALUES (?,?,?,?,?,?,?,1,?,?)").bind(id,String(x.full_name).trim(),String(x.username).trim().toLowerCase(),x.email?String(x.email).trim().toLowerCase():null,await hashPass(String(x.password)),role,branchId,now,now).run();
   await audit(env,u,branchId,"user.created","user",id,{role,username:String(x.username).trim().toLowerCase()});
   return send({ok:true,user:{id,full_name:String(x.full_name).trim(),username:String(x.username).trim().toLowerCase(),email:x.email||null,role,branch_id:branchId,active:1}},201)
  }
  const um=path.match(/^\/api\/users\/([a-f0-9-]+)$/i);
  if(um&&req.method==="PATCH"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const id=um[1],x=await req.json(),target=await env.DB.prepare("SELECT id,role,branch_id FROM users WHERE id=?").bind(id).first();if(!target)return send({error:"User not found"},404);
   if(target.role==="owner"&&u.role!=="owner")return send({error:"Only the owner can manage an owner account"},403);
   if(target.role==="owner"&&id===u.id&&x.role&&x.role!=="owner")return send({error:"You cannot change your own owner role"},400);
   const fields=["full_name","email","role","branch_id","active"],sets=[],vals=[];
   for(const k of fields)if(Object.prototype.hasOwnProperty.call(x,k)){if(k==="role"){const v=String(x[k]);if(!(u.role==="owner"&&v==="administrator")&&!["owner","administrator","branch_manager","accountant","cashier"].includes(v))return send({error:"Invalid role"},400);if(u.role!=="owner"&&["owner","administrator"].includes(v))return send({error:"Only the owner can assign administrator access"},403)}if(k==="active"&&![0,1,false,true].includes(x[k]))return send({error:"Invalid account status"},400);sets.push(k+"=?");vals.push(k==="active"?(x[k]?1:0):x[k])}
   if(x.password){if(String(x.password).length<8)return send({error:"Password must be at least 8 characters"},400);sets.push("password_hash=?");vals.push(await hashPass(String(x.password)))}
   if(!sets.length)return send({error:"No supported fields supplied"},400);sets.push("updated_at=?");vals.push(new Date().toISOString(),id);
   await env.DB.prepare("UPDATE users SET "+sets.join(",")+" WHERE id=?").bind(...vals).run();await audit(env,u,target.branch_id,"user.updated","user",id,{fields:Object.keys(x).filter(k=>k!=="password")});return send({ok:true})
  }
  if(path==="/api/staff"&&req.method==="GET"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const r=await env.DB.prepare("SELECT s.id,s.branch_id,s.full_name,s.job_title,s.phone,s.email,s.status,s.created_at,s.updated_at,b.name AS branch_name FROM staff s LEFT JOIN branches b ON b.id=s.branch_id ORDER BY s.full_name").all();return send({staff:r.results})
  }
  if(path==="/api/staff"&&req.method==="POST"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const x=await req.json();if(!x.full_name||!x.branch_id)return send({error:"Staff name and branch are required"},400);
   const br=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(x.branch_id).first();if(!br)return send({error:"Select an active branch"},400);
   const id=crypto.randomUUID(),now=new Date().toISOString();
   await env.DB.prepare("INSERT INTO staff (id,branch_id,full_name,job_title,phone,email,status,created_at,updated_at) VALUES (?,?,?,?,?,?,'active',?,?)").bind(id,x.branch_id,String(x.full_name).trim(),x.job_title||null,x.phone||null,x.email||null,now,now).run();await audit(env,u,x.branch_id,"staff.created","staff",id,{full_name:x.full_name,job_title:x.job_title||null});return send({ok:true,staff:{id,branch_id:x.branch_id,full_name:String(x.full_name).trim(),job_title:x.job_title||null,status:"active"}},201)
  }
  const sm=path.match(/^\/api\/staff\/([a-f0-9-]+)$/i);
  if(sm&&req.method==="PATCH"){
   if(!u||!["owner","administrator"].includes(u.role))return send({error:"Not authorized"},403);
   const id=sm[1],x=await req.json(),target=await env.DB.prepare("SELECT id,branch_id FROM staff WHERE id=?").bind(id).first();if(!target)return send({error:"Staff record not found"},404);
   const fields=["full_name","job_title","phone","email","status","branch_id"],sets=[],vals=[];for(const k of fields)if(Object.prototype.hasOwnProperty.call(x,k)){if(k==="status"&&![ "active","inactive"].includes(x[k]))return send({error:"Invalid staff status"},400);sets.push(k+"=?");vals.push(x[k])}
   if(!sets.length)return send({error:"No supported fields supplied"},400);sets.push("updated_at=?");vals.push(new Date().toISOString(),id);await env.DB.prepare("UPDATE staff SET "+sets.join(",")+" WHERE id=?").bind(...vals).run();await audit(env,u,target.branch_id,"staff.updated","staff",id,{fields:Object.keys(x)});return send({ok:true})
  }



  if(path==="/api/attendance"&&req.method==="GET"){
   if(!u||!["owner","administrator","branch_manager","accountant"].includes(u.role))return send({error:"Not authorized"},403);
   const date=new URL(req.url).searchParams.get("date")||new Date().toISOString().slice(0,10);
   let branchId=new URL(req.url).searchParams.get("branch_id")||u.branch_id;
   if(!/^[0-9]{4}-\\d{2}-\\d{2}$/.test(date))return send({error:"Use a valid attendance date"},400);
   if(u.role==="branch_manager")branchId=u.branch_id;
   if(!branchId)return send({error:"Select a branch"},400);
   const branch=await env.DB.prepare("SELECT id FROM branches WHERE id=?").bind(branchId).first();if(!branch)return send({error:"Branch not found"},404);
   const r=await env.DB.prepare("SELECT l.id AS learner_id,l.full_name,l.class_name,COALESCE(a.status,'') AS attendance_status,COALESCE(a.notes,'') AS attendance_notes FROM learners l LEFT JOIN attendance a ON a.learner_id=l.id AND a.attendance_date=? WHERE l.branch_id=? AND l.status='active' ORDER BY l.class_name,l.full_name").bind(date,branchId).all();
   return send({date,branch_id:branchId,records:r.results});
  }
  if(path==="/api/attendance"&&req.method==="POST"){
   if(!u||!["owner","administrator","branch_manager"].includes(u.role))return send({error:"Not authorized"},403);
   const x=await req.json(),date=String(x.date||""),branchId=u.role==="branch_manager"?u.branch_id:String(x.branch_id||"");
   if(!/^[0-9]{4}-\\d{2}-\\d{2}$/.test(date)||!branchId||!Array.isArray(x.records)||!x.records.length||x.records.length>500)return send({error:"A valid date, branch and 1–500 attendance records are required"},400);
   const branch=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(branchId).first();if(!branch)return send({error:"Selected branch is unavailable"},400);
   const allowed=new Set(["present","absent","late","excused"]),ids=[...new Set(x.records.map(v=>String(v.learner_id||"")))];
   if(ids.length!==x.records.length)return send({error:"Duplicate learner in attendance submission"},400);
   const learners=await env.DB.prepare("SELECT id FROM learners WHERE branch_id=? AND status='active' AND id IN ("+ids.map(()=>"?").join(",")+")").bind(branchId,...ids).all();
   if(learners.results.length!==ids.length)return send({error:"One or more learners do not belong to this branch or are inactive"},400);
   const now=new Date().toISOString(),ops=[];
   for(const item of x.records){const status=String(item.status||"");if(!allowed.has(status))return send({error:"Invalid attendance status"},400);ops.push(env.DB.prepare("INSERT INTO attendance (id,branch_id,learner_id,attendance_date,status,notes,recorded_by,created_at) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT(learner_id,attendance_date) DO UPDATE SET status=excluded.status,notes=excluded.notes,recorded_by=excluded.recorded_by").bind(crypto.randomUUID(),branchId,String(item.learner_id),date,status,item.notes?String(item.notes).slice(0,500):null,u.id,now))}
   await env.DB.batch(ops);await audit(env,u,branchId,"attendance.saved","attendance",null,{date,count:ops.length});
   return send({ok:true,date,count:ops.length});
  }
  if(path==="/api/learners"&&req.method==="GET"){
   if(!u)return send({error:"Authentication required"},401);
   if(!["owner","administrator","branch_manager","accountant","cashier"].includes(u.role))return send({error:"Not authorized"},403);
   const sql="SELECT l.id,l.branch_id,l.full_name,l.date_of_birth,l.guardian_name,l.guardian_phone,l.class_name,l.enrollment_date,l.status,l.notes,l.created_at,l.updated_at,b.name AS branch_name FROM learners l LEFT JOIN branches b ON b.id=l.branch_id";
   const r=(u.role==="owner"||u.role==="administrator")?await env.DB.prepare(sql+" ORDER BY l.full_name").all():await env.DB.prepare(sql+" WHERE l.branch_id=? ORDER BY l.full_name").bind(u.branch_id).all();
   return send({learners:r.results});
  }
  if(path==="/api/learners"&&req.method==="POST"){
   if(!u||!["owner","administrator","branch_manager"].includes(u.role))return send({error:"Not authorized"},403);
   const x=await req.json();if(!x.full_name||!String(x.full_name).trim()||!x.branch_id)return send({error:"Learner name and branch are required"},400);
   if(u.role==="branch_manager"&&x.branch_id!==u.branch_id)return send({error:"You can only add learners to your assigned branch"},403);
   const br=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(x.branch_id).first();if(!br)return send({error:"Selected branch is unavailable"},400);
   const status=x.status||"active";if(!["active","inactive"].includes(status))return send({error:"Invalid learner status"},400);
   const id=crypto.randomUUID(),now=new Date().toISOString();
   await env.DB.prepare("INSERT INTO learners (id,branch_id,full_name,date_of_birth,guardian_name,guardian_phone,class_name,enrollment_date,status,notes,created_at,updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)").bind(id,x.branch_id,String(x.full_name).trim(),x.date_of_birth||null,x.guardian_name||null,x.guardian_phone||null,x.class_name||null,x.enrollment_date||null,status,x.notes||null,now,now).run();
   await audit(env,u,x.branch_id,"learner.created","learner",id,{full_name:String(x.full_name).trim()});return send({ok:true,learner:{id,branch_id:x.branch_id,full_name:String(x.full_name).trim(),status}},201);
  }
  const lm=path.match(/^\/api\/learners\/([a-f0-9-]+)$/i);
  if(lm&&req.method==="PATCH"){
   if(!u||!["owner","administrator","branch_manager"].includes(u.role))return send({error:"Not authorized"},403);
   const id=lm[1],x=await req.json(),target=await env.DB.prepare("SELECT id,branch_id FROM learners WHERE id=?").bind(id).first();if(!target)return send({error:"Learner not found"},404);
   if(u.role==="branch_manager"&&target.branch_id!==u.branch_id)return send({error:"You can only edit learners in your assigned branch"},403);
   if(x.branch_id&&x.branch_id!==target.branch_id&&u.role!=="owner"&&u.role!=="administrator")return send({error:"Only an administrator can transfer a learner between branches"},403);
   if(x.branch_id){const br=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(x.branch_id).first();if(!br)return send({error:"Selected branch is unavailable"},400)}
   const fields=["full_name","date_of_birth","guardian_name","guardian_phone","class_name","enrollment_date","status","notes","branch_id"],sets=[],vals=[];
   for(const k of fields)if(Object.prototype.hasOwnProperty.call(x,k)){if(k==="status"&&!["active","inactive"].includes(x[k]))return send({error:"Invalid learner status"},400);if(k==="full_name"&&!String(x[k]||"").trim())return send({error:"Learner name cannot be empty"},400);sets.push(k+"=?");vals.push(x[k]=== ""?null:x[k])}
   if(!sets.length)return send({error:"No supported fields supplied"},400);
   sets.push("updated_at=?");vals.push(new Date().toISOString(),id);await env.DB.prepare("UPDATE learners SET "+sets.join(",")+" WHERE id=?").bind(...vals).run();
   await audit(env,u,target.branch_id,"learner.updated","learner",id,{fields:Object.keys(x)});return send({ok:true});
  }

  if(path==="/api/sync/pull"&&req.method==="GET"){
   if(!u)return send({error:"Authentication required"},401);
   let branchId=new URL(req.url).searchParams.get("branch_id")||"";
   if(!["owner","administrator","accountant"].includes(u.role))branchId=u.branch_id;
   if(branchId&&branchId!=="all"){const br=await env.DB.prepare("SELECT id FROM branches WHERE id=?").bind(branchId).first();if(!br)return send({error:"Branch not found"},404)}
   const since=new URL(req.url).searchParams.get("since")||"";
   let sql="SELECT entity_type,record_id,branch_id,data_json,revision,updated_at,deleted_at FROM app_records";
   const where=[],vals=[];
   if(branchId&&branchId!=="all"){where.push("(branch_id=? OR branch_id IS NULL)");vals.push(branchId)}
   if(since){where.push("updated_at>?");vals.push(since)}
   if(where.length)sql+=" WHERE "+where.join(" AND ");
   sql+=" ORDER BY updated_at ASC LIMIT 5000";
   const rows=await env.DB.prepare(sql).bind(...vals).all();
   return send({records:rows.results.map(r=>({...r,data:JSON.parse(r.data_json||"{}")})),server_time:new Date().toISOString(),branch_id:branchId||"all"});
  }
  if(path==="/api/sync/push"&&req.method==="POST"){
   if(!u)return send({error:"Authentication required"},401);
   const x=await req.json(),ops=x.operations;
   if(!Array.isArray(ops)||!ops.length||ops.length>200)return send({error:"Submit 1–200 queued operations"},400);
   const admins=["owner","administrator"],roleMap={branch_manager:["learner","attendance","care_log","notice"],cashier:["receipt"],accountant:["expense"]};
   const types=["learner","receipt","attendance","care_log","notice","expense","notification","settings"];
   let accepted=0,duplicates=0;const skipped=[];
   for(const op of ops){
    const opId=String(op.op_id||""),type=String(op.entity_type||""),recordId=String(op.record_id||""),action=String(op.action||"upsert");
    if(!opId||opId.length>120||!types.includes(type)||!recordId||recordId.length>160||!["upsert","delete"].includes(action)){skipped.push({op_id:opId,error:"Invalid operation"});continue}
    if(!admins.includes(u.role)&&!(roleMap[u.role]||[]).includes(type)){skipped.push({op_id:opId,error:"Your role cannot update "+type});continue}
    const data=op.data&&typeof op.data==="object"&&!Array.isArray(op.data)?op.data:{};
    const branchId=String(op.branch_id||data.branchId||u.branch_id||"");
    if(type!=="settings"&&!branchId){skipped.push({op_id:opId,error:"Branch is required"});continue}
    if(!admins.includes(u.role)&&branchId!==String(u.branch_id||"")){skipped.push({op_id:opId,error:"You can only sync your assigned branch"});continue}
    if(branchId){const br=await env.DB.prepare("SELECT id FROM branches WHERE id=? AND status='active'").bind(branchId).first();if(!br){skipped.push({op_id:opId,error:"Branch is unavailable"});continue}}
    if(type==="attendance"&&action==="upsert"){
     const learnerId=String(data.learnerId||data.learner_id||""),date=String(data.date||""),status=String(data.status||"").toLowerCase();
     if(!learnerId||!new RegExp("^[0-9]{4}-[0-9]{2}-[0-9]{2}$").test(date)||!["present","absent","late","excused"].includes(status)){skipped.push({op_id:opId,error:"Attendance needs a valid learner, date and status"});continue}
     const learner=await env.DB.prepare("SELECT id FROM learners WHERE id=? AND branch_id=? AND status='active'").bind(learnerId,branchId).first();
     if(!learner){skipped.push({op_id:opId,error:"Sync the learner before syncing attendance"});continue}
    }
    if(await env.DB.prepare("SELECT id FROM app_record_versions WHERE op_id=?").bind(opId).first()){duplicates++;continue}
    const old=await env.DB.prepare("SELECT data_json,revision FROM app_records WHERE entity_type=? AND record_id=?").bind(type,recordId).first();
    const oldData=old?JSON.parse(old.data_json||"{}"):{},merged={...oldData,...data},now=new Date().toISOString(),revision=(old?.revision||0)+1;
    for(const k of ["categoryFeesCents","categorySplitCents"])if(oldData[k]&&data[k]&&typeof data[k]==="object")merged[k]={...oldData[k],...data[k]};
    await env.DB.batch([
     env.DB.prepare("INSERT INTO app_record_versions (id,op_id,entity_type,record_id,branch_id,action,payload_json,client_updated_at,server_received_at,user_id) VALUES (?,?,?,?,?,?,?,?,?,?)").bind(crypto.randomUUID(),opId,type,recordId,branchId||null,action,action==="delete"?null:JSON.stringify(data),String(op.client_updated_at||""),now,u.id),
     env.DB.prepare("INSERT INTO app_records (entity_type,record_id,branch_id,data_json,revision,updated_at,updated_by,deleted_at) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT(entity_type,record_id) DO UPDATE SET branch_id=excluded.branch_id,data_json=excluded.data_json,revision=excluded.revision,updated_at=excluded.updated_at,updated_by=excluded.updated_by,deleted_at=excluded.deleted_at").bind(type,recordId,branchId||null,JSON.stringify(merged),revision,now,u.id,action==="delete"?now:null)
    ]);
    if(action==="upsert"&&type==="learner"){
     const name=String(merged.name||merged.full_name||"").trim();
     if(name)await env.DB.prepare("INSERT INTO learners (id,branch_id,full_name,guardian_name,guardian_phone,class_name,status,notes,created_at,updated_at) VALUES (?,?,?,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET branch_id=excluded.branch_id,full_name=excluded.full_name,guardian_name=excluded.guardian_name,guardian_phone=excluded.guardian_phone,class_name=excluded.class_name,status=excluded.status,notes=excluded.notes,updated_at=excluded.updated_at").bind(recordId,branchId,name,merged.guardian||merged.guardian_name||null,merged.phone||merged.guardian_phone||null,merged.group||merged.class_name||null,merged.active===false?"inactive":"active",merged.notes||null,now,now).run();
    }
    if(action==="upsert"&&type==="attendance"){
     const learnerId=String(merged.learnerId||merged.learner_id||""),date=String(merged.date||""),status=String(merged.status||"").toLowerCase();
     await env.DB.prepare("INSERT INTO attendance (id,branch_id,learner_id,attendance_date,status,notes,recorded_by,created_at) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT(learner_id,attendance_date) DO UPDATE SET status=excluded.status,notes=excluded.notes,recorded_by=excluded.recorded_by").bind(recordId,branchId,learnerId,date,status,merged.note||merged.notes||null,u.id,now).run();
    }
    if(action==="upsert"&&type==="receipt"){
     const receiptNo=String(merged.receiptNo||merged.receipt_number||"").trim(),amount=Math.max(0,Math.round(Number(merged.totalCents||merged.amount_minor||0)));
     if(receiptNo&&amount>0){
      const issuedAt=(merged.date||now.slice(0,10))+"T12:00:00.000Z";
      let learnerId=String(merged.learnerId||"")||null,paymentId=null;
      if(learnerId){
       const learner=await env.DB.prepare("SELECT id FROM learners WHERE id=? AND branch_id=?").bind(learnerId,branchId).first();
       if(learner){
        paymentId="pay-"+recordId;
        await env.DB.prepare("INSERT OR IGNORE INTO payments (id,branch_id,learner_id,amount_minor,currency,payment_method,reference,paid_at,recorded_by) VALUES (?,?,?,?,?,?,?,?,?)").bind(paymentId,branchId,learnerId,amount,"USD",merged.paymentMethod||"Cash",receiptNo,issuedAt,u.id).run();
       }else learnerId=null;
      }
      await env.DB.prepare("INSERT OR IGNORE INTO receipts (id,branch_id,learner_id,payment_id,receipt_number,amount_minor,currency,fee_type,issued_at,issued_by) VALUES (?,?,?,?,?,?,?,?,?,?)").bind(recordId,branchId,learnerId,paymentId,receiptNo,amount,"USD",merged.forText||"School Fees",issuedAt,u.id).run();
     }
    }
    await audit(env,u,branchId||null,"sync."+action,type,recordId,{op_id:opId,revision});accepted++;
   }
   return send({ok:true,accepted,duplicates,skipped,server_time:new Date().toISOString()});
  }

  return send({error:"Not found"},404)
 }catch(e){console.error("TinyToes API failure",path,e?.message||String(e));return send({error:"Server error; request could not be completed",detail:String(e?.message||e).slice(0,180)},500)}
}};
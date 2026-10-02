import { NextResponse } from "next/server";
export const dynamic="force-dynamic";
export async function GET(_request:Request,{params}:{params:Promise<{id:string}>}){
  const {id}=await params;if(!/^\d+$/.test(id))return new NextResponse(null,{status:400});
  const base=(process.env.COMMERCE_API_SERVER_URL??process.env.COMMERCE_API_BASE_URL??"http://127.0.0.1:8081").replace(/\/$/,"");
  const response=await fetch(`${base}/api/v1/catalog/editorial/assets/${id}`,{cache:"no-store"});
  return new NextResponse(response.body,{status:response.status,headers:{"content-type":response.headers.get("content-type")??"application/octet-stream","cache-control":"no-store","x-content-type-options":"nosniff"}});
}

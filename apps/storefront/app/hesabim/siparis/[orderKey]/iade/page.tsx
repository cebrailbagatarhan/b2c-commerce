import { StoreHeader } from "@/app/components/store-header";
import { ReturnsView } from "./returns-view";
export default async function Page({params}:{params:Promise<{orderKey:string}>}){const {orderKey}=await params;return <><StoreHeader/><main id="main-content" className="account-page"><ReturnsView key={orderKey} orderKey={orderKey}/></main></>;}

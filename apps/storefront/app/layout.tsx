import type { Metadata } from "next";
import { CartProvider } from "@/app/cart/cart-provider";
import "./globals.css";

export const metadata: Metadata = {
  title: "29 Harf AVM",
  description: "29 Harf AVM müşteri mağazası",
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="tr"><body><CartProvider>{children}</CartProvider></body></html>;
}

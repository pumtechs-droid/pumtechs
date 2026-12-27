import type { Metadata } from "next"
import "../src/styles.css"

export const metadata: Metadata = {
  title: "PUM TECHS | PUM-GUARD",
  description: "PUM TECHS PUM-GUARD owner dashboard for protected devices, recovery sightings, and remote security actions.",
}

export const viewport = { themeColor: "#3c804d" }

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="en"><body>{children}</body></html>
}

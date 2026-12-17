import Image from "next/image";
import logo from "@/assets/logo.png";

/** The HealthPLUS store logo (shop, cart and green cross), as in the Android app. Decorative next to the app's name. */
export function AppLogo({ size }: { size: number }) {
  return <Image src={logo} alt="" width={size} height={size} unoptimized priority style={{ flex: "none", display: "block" }} />;
}

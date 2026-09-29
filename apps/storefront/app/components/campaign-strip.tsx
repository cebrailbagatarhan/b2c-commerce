import type { ActiveCampaign } from "@/lib/catalog-data";

function discountLabel(campaign: ActiveCampaign) {
  if (campaign.discountValue === null || campaign.discountType === null) return null;
  return campaign.discountType === "PERCENT"
    ? "%" + campaign.discountValue + " indirim"
    : new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" }).format(campaign.discountValue) + " indirim";
}

export function CampaignStrip({ campaigns }: { campaigns: ActiveCampaign[] }) {
  if (!campaigns.length) return null;

  return (
    <section className="live-campaigns" aria-label="Aktif kampanyalar">
      {campaigns.slice(0, 3).map((campaign) => {
        const discount = discountLabel(campaign);
        return (
          <article className="live-campaign" key={campaign.slug}>
            <div>
              <span>Aktif kampanya</span>
              <strong>{campaign.bannerText || campaign.name}</strong>
              {discount && <small>{discount}</small>}
              <a href={`/firsatlar/${campaign.slug}`}>Koleksiyonu incele →</a>
            </div>
            {campaign.couponCode && (
              <div className="live-campaign__coupon" aria-label={"Kupon kodu " + campaign.couponCode}>
                <small>Kupon</small>
                <strong>{campaign.couponCode}</strong>
              </div>
            )}
          </article>
        );
      })}
    </section>
  );
}

export default function CategoryLoading() {
  return (
    <main className="catalog-page" aria-busy="true" aria-label="Kategori yükleniyor">
      <div className="skeleton skeleton--title" />
      <div className="skeleton-grid">{Array.from({ length: 8 }).map((_, index) => <div className="skeleton skeleton--card" key={index} />)}</div>
    </main>
  );
}

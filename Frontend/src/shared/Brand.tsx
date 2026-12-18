/** Identidad compartida de acceso, activación y navegación (real y demo). */
export function Brand({ className = '' }: { className?: string }) {
  return (
    <div className={'brand' + (className ? ' ' + className : '')} role="img" aria-label="DataAnalitics Enterprise">
      <img className="brand-symbol" src={import.meta.env.BASE_URL + 'brand/ciclo-color.svg'} width="44" height="44" alt="" aria-hidden="true" />
      <div className="brand-wordmark" aria-hidden="true">
        <strong>DataAnalitics</strong>
        <span className="brand-enterprise">Enterprise</span>
      </div>
    </div>
  );
}

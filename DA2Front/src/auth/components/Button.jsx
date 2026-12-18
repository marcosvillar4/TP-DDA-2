import "../styles/Button.css";

export function Button({ children, loading, loadingText = "Ingresando...", ...props }) {
  return (
    <button className="button" disabled={loading} {...props}>
      {loading ? loadingText : children}
    </button>
  );
}